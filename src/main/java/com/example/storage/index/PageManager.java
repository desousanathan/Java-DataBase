package com.example.storage.index;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

public final class PageManager implements AutoCloseable {
    public static final int PAGE_SIZE = 4096;
    public static final long META_PAGE_ID = 0L;

    private final Path file;
    private final FileChannel channel;

    public PageManager(Path file) throws IOException {
        Files.createDirectories(file.getParent());
        this.file = file;
        this.channel = FileChannel.open(file,
            StandardOpenOption.CREATE,
            StandardOpenOption.READ,
            StandardOpenOption.WRITE);
        ensureMeta();
    }

    private void ensureMeta() throws IOException {
        if (channel.size() < PAGE_SIZE) {
            ByteBuffer buf = ByteBuffer.allocate(PAGE_SIZE);
            buf.putLong(0, -1L); // root page id unset
            buf.position(0);
            channel.position(channel.size());
            while (buf.hasRemaining()) channel.write(buf);
            channel.force(false);
        }
    }

    public synchronized int allocatePage() throws IOException {
        long newPageId = channel.size() / PAGE_SIZE;
        ByteBuffer zeros = ByteBuffer.allocate(PAGE_SIZE);
        channel.position(channel.size());
        while (zeros.hasRemaining()) channel.write(zeros);
        channel.force(false);
        return (int)newPageId;
    }

    public synchronized ByteBuffer readPage(int pageId) throws IOException {
        long pos = (long) pageId * PAGE_SIZE;
        ByteBuffer buf = ByteBuffer.allocate(PAGE_SIZE);
        int total = 0;
        while (buf.hasRemaining()) {
            int r = channel.read(buf, pos + total);
            if (r < 0) break;
            if (r == 0) throw new IOException("Unable to read page");
            total += r;
        }
        buf.flip();
        return buf;
    }

    public synchronized void writePage(int pageId, ByteBuffer buf) throws IOException {
        long pos = (long) pageId * PAGE_SIZE;
        buf.rewind();
        channel.position(pos);
        while (buf.hasRemaining()) channel.write(buf);
        channel.force(false);
    }

    public synchronized long readRootPageId() throws IOException {
        ByteBuffer buf = readPage((int)META_PAGE_ID);
        return buf.getLong(0);
    }

    public synchronized void writeRootPageId(long rootId) throws IOException {
        ByteBuffer buf = ByteBuffer.allocate(PAGE_SIZE);
        buf.putLong(0, rootId);
        buf.rewind();
        writePage((int)META_PAGE_ID, buf);
    }

    @Override
    public synchronized void close() throws Exception {
        channel.force(false);
        channel.close();
    }
}
