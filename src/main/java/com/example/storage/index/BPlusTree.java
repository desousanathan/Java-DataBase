package com.example.storage.index;

import com.example.storage.RecordPointer;

import java.io.Closeable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Minimal persistent B+ tree optimized for small workloads and tests.
 * - Single-page root at start (leaf)
 * - Supports split of root into internal node with two leaf children
 * - Stores leaf entries as: [keyLen:int][keyBytes][valuePos:long][valueSize:int][deleted:byte]
 * - Internal root stores: [child0:int][key0Len:int][key0Bytes][child1:int]
 * This is intentionally minimal and not feature-complete.
 */
public final class BPlusTree implements Closeable {
    private static final byte PAGE_TYPE_LEAF = 1;
    private static final byte PAGE_TYPE_INTERNAL = 2;

    private final PageManager pm;
    private int rootPageId;

    private BPlusTree(PageManager pm) throws IOException {
        this.pm = pm;
        long root = pm.readRootPageId();
        if (root < 0) {
            // allocate first leaf page
            int leaf = pm.allocatePage();
            rootPageId = leaf;
            pm.writeRootPageId(rootPageId);
        } else {
            rootPageId = (int) root;
        }
    }

    public static BPlusTree open(Path directory) throws IOException {
        Path file = directory.resolve("index.db");
        PageManager pm = new PageManager(file);
        return new BPlusTree(pm);
    }

    @Override
    public void close() throws IOException {
        try {
            pm.close();
        } catch (Exception e) {
            throw new IOException(e);
        }
    }

    public synchronized Optional<RecordPointer> get(String key) throws IOException {
        // Start at root; since tree is small, support only leaf root or internal root with 2 children
        ByteBuffer rootBuf = pm.readPage(rootPageId);
        byte type = rootBuf.get(0);
        if (type == PAGE_TYPE_LEAF) {
            return getFromLeaf(rootBuf, key);
        } else if (type == PAGE_TYPE_INTERNAL) {
            int child0 = rootBuf.getInt(1);
            int key0Len = rootBuf.getInt(5);
            byte[] key0Bytes = new byte[key0Len];
            rootBuf.position(9);
            rootBuf.get(key0Bytes);
            String key0 = new String(key0Bytes, StandardCharsets.UTF_8);
            int child1Pos = 9 + key0Len;
            int child1 = rootBuf.getInt(child1Pos);
            // choose child
            if (key.compareTo(key0) < 0) {
                return getFromLeaf(pm.readPage(child0), key);
            } else {
                return getFromLeaf(pm.readPage(child1), key);
            }
        }
        return Optional.empty();
    }

    private Optional<RecordPointer> getFromLeaf(ByteBuffer leafBuf, String key) {
        int keyCount = leafBuf.getInt(1);
        int pos = 5;
        for (int i = 0; i < keyCount; i++) {
            int klen = leafBuf.getInt(pos);
            pos += 4;
            byte[] kbytes = new byte[klen];
            leafBuf.position(pos);
            leafBuf.get(kbytes);
            pos += klen;
            long valuePos = leafBuf.getLong(pos);
            pos += 8;
            int valueSize = leafBuf.getInt(pos);
            pos += 4;
            byte deleted = leafBuf.get(pos);
            pos += 1;
            String k = new String(kbytes, StandardCharsets.UTF_8);
            if (k.equals(key)) {
                if (deleted == 1) return Optional.of(RecordPointer.deletedPointer());
                return Optional.of(new RecordPointer(valuePos, valueSize, false));
            }
        }
        return Optional.empty();
    }

    public synchronized void put(String key, RecordPointer pointer) throws IOException {
        // read root
        ByteBuffer rootBuf = pm.readPage(rootPageId);
        byte type = rootBuf.get(0);
        if (type == PAGE_TYPE_LEAF) {
            // attempt to insert into root leaf
            List<Entry> entries = readAllLeafEntries(rootBuf);
            int exists = findKeyIndex(entries, key);
            if (exists >= 0) {
                // replace
                entries.get(exists).valuePos = pointer.valuePosition();
                entries.get(exists).valueSize = pointer.valueSize();
                entries.get(exists).deleted = pointer.deleted();
                writeLeaf(rootPageId, entries);
                return;
            }
            entries.add(new Entry(key, pointer.valuePosition(), pointer.valueSize(), pointer.deleted()));
            entries.sort(Comparator.comparing(e -> e.key));
            int approxSize = estimateLeafSize(entries);
            if (approxSize <= PageManager.PAGE_SIZE - 64) {
                writeLeaf(rootPageId, entries);
                return;
            }
            // need to split
            int rightPage = pm.allocatePage();
            List<Entry> left = entries.subList(0, entries.size() / 2);
            List<Entry> right = new ArrayList<>(entries.subList(entries.size() / 2, entries.size()));
            writeLeaf(rootPageId, left);
            writeLeaf(rightPage, right);
            // create new internal root
            int newRoot = pm.allocatePage();
            ByteBuffer buf = ByteBuffer.allocate(PageManager.PAGE_SIZE);
            buf.put(PAGE_TYPE_INTERNAL); // 1 byte
            // child0 at offset 1
            buf.putInt(1, rootPageId);
            // key0 after that
            byte[] rightFirst = right.get(0).key.getBytes(StandardCharsets.UTF_8);
            int key0Len = rightFirst.length;
            buf.putInt(5, key0Len);
            buf.position(9);
            buf.put(rightFirst);
            int child1Pos = 9 + key0Len;
            buf.putInt(child1Pos, rightPage);
            pm.writePage(newRoot, buf);
            rootPageId = newRoot;
            pm.writeRootPageId(rootPageId);
            return;
        } else if (type == PAGE_TYPE_INTERNAL) {
            // For simplicity support only two-child root
            int child0 = rootBuf.getInt(1);
            int key0Len = rootBuf.getInt(5);
            rootBuf.position(9);
            byte[] key0Bytes = new byte[key0Len];
            rootBuf.get(key0Bytes);
            String key0 = new String(key0Bytes, StandardCharsets.UTF_8);
            int child1Pos = 9 + key0Len;
            int child1 = rootBuf.getInt(child1Pos);
            int target = key.compareTo(key0) < 0 ? child0 : child1;
            // delegate to leaf operations
            ByteBuffer leafBuf = pm.readPage(target);
            List<Entry> entries = readAllLeafEntries(leafBuf);
            int exists = findKeyIndex(entries, key);
            if (exists >= 0) {
                entries.get(exists).valuePos = pointer.valuePosition();
                entries.get(exists).valueSize = pointer.valueSize();
                entries.get(exists).deleted = pointer.deleted();
                writeLeaf(target, entries);
                return;
            }
            entries.add(new Entry(key, pointer.valuePosition(), pointer.valueSize(), pointer.deleted()));
            entries.sort(Comparator.comparing(e -> e.key));
            int approxSize = estimateLeafSize(entries);
            if (approxSize <= PageManager.PAGE_SIZE - 64) {
                writeLeaf(target, entries);
                return;
            }
            // split child
            int newRight = pm.allocatePage();
            List<Entry> left = entries.subList(0, entries.size() / 2);
            List<Entry> right = new ArrayList<>(entries.subList(entries.size() / 2, entries.size()));
            writeLeaf(target, left);
            writeLeaf(newRight, right);
            // update internal keys: set key0 to first key of right child if target==child1 or update children accordingly
            // Simplify: rebuild internal with two child pointers and key = first key of right child
            byte[] rightFirst = right.get(0).key.getBytes(StandardCharsets.UTF_8);
            int key0LenNew = rightFirst.length;
            ByteBuffer ib = ByteBuffer.allocate(PageManager.PAGE_SIZE);
            ib.put(PAGE_TYPE_INTERNAL);
            if (target == child0) {
                ib.putInt(1, target);
                ib.putInt(5, key0LenNew);
                ib.position(9);
                ib.put(rightFirst);
                ib.putInt(9 + key0LenNew, child1);
            } else {
                ib.putInt(1, child0);
                ib.putInt(5, key0LenNew);
                ib.position(9);
                ib.put(rightFirst);
                ib.putInt(9 + key0LenNew, newRight);
            }
            pm.writePage(rootPageId, ib);
            return;
        }
    }

    public synchronized void delete(String key) throws IOException {
        // mark deleted in leaf
        Optional<RecordPointer> p = get(key);
        if (p.isEmpty()) return;
        RecordPointer rp = p.get();
        put(key, RecordPointer.deletedPointer());
    }

    private List<Entry> readAllLeafEntries(ByteBuffer leafBuf) {
        List<Entry> entries = new ArrayList<>();
        byte type = leafBuf.get(0);
        if (type != PAGE_TYPE_LEAF) return entries;
        int keyCount = leafBuf.getInt(1);
        int pos = 5;
        for (int i = 0; i < keyCount; i++) {
            int klen = leafBuf.getInt(pos);
            pos += 4;
            byte[] kbytes = new byte[klen];
            leafBuf.position(pos);
            leafBuf.get(kbytes);
            pos += klen;
            long vpos = leafBuf.getLong(pos);
            pos += 8;
            int vsize = leafBuf.getInt(pos);
            pos += 4;
            byte deleted = leafBuf.get(pos);
            pos += 1;
            entries.add(new Entry(new String(kbytes, StandardCharsets.UTF_8), vpos, vsize, deleted == 1));
        }
        return entries;
    }

    private int findKeyIndex(List<Entry> entries, String key) {
        for (int i = 0; i < entries.size(); i++) if (entries.get(i).key.equals(key)) return i;
        return -1;
    }

    private int estimateLeafSize(List<Entry> entries) {
        int sz = 5; // header
        for (Entry e : entries) {
            sz += 4 + e.key.getBytes(StandardCharsets.UTF_8).length + 8 + 4 + 1;
        }
        return sz;
    }

    private void writeLeaf(int pageId, List<Entry> entries) throws IOException {
        ByteBuffer buf = ByteBuffer.allocate(PageManager.PAGE_SIZE);
        buf.put(PAGE_TYPE_LEAF);
        buf.putInt(1, entries.size());
        buf.position(5);
        for (Entry e : entries) {
            byte[] kb = e.key.getBytes(StandardCharsets.UTF_8);
            buf.putInt(kb.length);
            buf.put(kb);
            buf.putLong(e.valuePos);
            buf.putInt(e.valueSize);
            buf.put((byte) (e.deleted ? 1 : 0));
        }
        pm.writePage(pageId, buf);
    }

    private static final class Entry {
        final String key;
        long valuePos;
        int valueSize;
        boolean deleted;

        Entry(String key, long valuePos, int valueSize, boolean deleted) {
            this.key = key;
            this.valuePos = valuePos;
            this.valueSize = valueSize;
            this.deleted = deleted;
        }
    }
}
