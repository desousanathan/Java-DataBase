package com.example.storage.sql;

import com.example.storage.StorageEngine;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Very small SQL subset implementation mapping tables to StorageEngine instances.
 * Supported statements (simple forms):
 * - CREATE TABLE name (key TEXT, value BLOB)
 * - INSERT INTO name (key, value) VALUES ('k','v')
 * - SELECT value FROM name WHERE key='k'
 * - DELETE FROM name WHERE key='k'
 *
 * This is intentionally tiny and for learning / demo purposes only.
 */
public final class SqlEngine implements AutoCloseable {
    private final Path root;
    private final Map<String, StorageEngine> tables = new HashMap<>();

    private static final Pattern CREATE_RE = Pattern.compile("CREATE\\s+TABLE\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*\\(.*\\)", Pattern.CASE_INSENSITIVE);
    private static final Pattern INSERT_RE = Pattern.compile("INSERT\\s+INTO\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*\\(\\s*key\\s*,\\s*value\\s*\\)\\s*VALUES\\s*\\(\\s*'([^']*)'\\s*,\\s*'([^']*)'\\s*\\)", Pattern.CASE_INSENSITIVE);
    private static final Pattern SELECT_RE = Pattern.compile("SELECT\\s+value\\s+FROM\\s+([A-Za-z_][A-Za-z0-9_]*)\\s+WHERE\\s+key\\s*=\\s*'([^']*)'", Pattern.CASE_INSENSITIVE);
    private static final Pattern DELETE_RE = Pattern.compile("DELETE\\s+FROM\\s+([A-Za-z_][A-Za-z0-9_]*)\\s+WHERE\\s+key\\s*=\\s*'([^']*)'", Pattern.CASE_INSENSITIVE);

    public SqlEngine(Path root) throws IOException {
        this.root = root;
        // nothing to do yet
    }

    public synchronized String execute(String sql) throws IOException {
        sql = sql.trim();
        Matcher m;
        m = CREATE_RE.matcher(sql);
        if (m.matches()) {
            String table = m.group(1);
            createTable(table);
            return "OK";
        }
        m = INSERT_RE.matcher(sql);
        if (m.matches()) {
            String table = m.group(1);
            String key = m.group(2);
            String value = m.group(3);
            ensureTableOpen(table);
            StorageEngine se = tables.get(table);
            se.put(key, value.getBytes(StandardCharsets.UTF_8));
            return "OK";
        }
        m = SELECT_RE.matcher(sql);
        if (m.matches()) {
            String table = m.group(1);
            String key = m.group(2);
            ensureTableOpen(table);
            StorageEngine se = tables.get(table);
            Optional<byte[]> v = se.get(key);
            return v.map(bytes -> new String(bytes, StandardCharsets.UTF_8)).orElse("<null>");
        }
        m = DELETE_RE.matcher(sql);
        if (m.matches()) {
            String table = m.group(1);
            String key = m.group(2);
            ensureTableOpen(table);
            StorageEngine se = tables.get(table);
            se.delete(key);
            return "OK";
        }
        throw new IllegalArgumentException("Unsupported SQL or invalid syntax: " + sql);
    }

    private void createTable(String table) throws IOException {
        Path tableDir = root.resolve(table);
        if (!tables.containsKey(table)) {
            StorageEngine se = StorageEngine.open(tableDir);
            tables.put(table, se);
        }
    }

    private void ensureTableOpen(String table) throws IOException {
        if (!tables.containsKey(table)) {
            createTable(table);
        }
    }

    @Override
    public synchronized void close() throws Exception {
        for (StorageEngine se : tables.values()) {
            se.close();
        }
        tables.clear();
    }
}
