package com.example.storage.sql;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.file.Path;

/**
 * Simple interactive REPL for the tiny SQL engine.
 * Usage: java -cp target/classes com.example.storage.sql.SqlCli [data-root]
 * If data-root is omitted, "storage-data" is used.
 */
public final class SqlCli {
    public static void main(String[] args) {
        Path root = args.length > 0 ? Path.of(args[0]) : Path.of("storage-data");
        System.out.println("SQL REPL — very small subset: CREATE, INSERT, SELECT, DELETE. Type 'exit' or 'quit' to leave.");
        try (SqlEngine sql = new SqlEngine(root);
             BufferedReader br = new BufferedReader(new InputStreamReader(System.in))) {
            while (true) {
                System.out.print("sql> ");
                String line = br.readLine();
                if (line == null) break; // EOF
                line = line.trim();
                if (line.isEmpty()) continue;
                String l = line.toLowerCase();
                if (l.equals("exit") || l.equals("quit")) break;
                if (l.equals("help") || l.equals(".help")) {
                    System.out.println("Supported statements: CREATE TABLE name(...), INSERT INTO name (key, value) VALUES ('k','v'), SELECT value FROM name WHERE key='k', DELETE FROM name WHERE key='k'");
                    continue;
                }
                try {
                    String result = sql.execute(line);
                    System.out.println(result);
                } catch (Exception e) {
                    System.out.println("ERROR: " + e.getMessage());
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
            System.exit(1);
        }
        System.out.println("Goodbye.");
    }
}
