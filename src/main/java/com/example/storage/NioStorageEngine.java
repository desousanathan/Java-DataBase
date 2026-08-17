package com.example.storage;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.charset.StandardCharsets;
import com.example.storage.index.BPlusTree;

import java.util.Optional;

final class NioStorageEngine implements StorageEngine {
    // Header layout: [entryType:1][keyLength:4][valueLength:4] = 9 bytes
    private static final int HEADER_SIZE = 1 + Integer.BYTES + Integer.BYTES;
    private static final byte ENTRY_PUT = 1;
    private static final byte ENTRY_DELETE = 2;

    private final Path directory;
    private final FileChannel channel;
    private final Path dataFile;
    private final BPlusTree index;

    public NioStorageEngine(Path directory) throws IOException {
        this.directory = directory;
        Files.createDirectories(directory);
        this.dataFile = directory.resolve("data.db");
        this.channel = FileChannel.open(
            dataFile,
            StandardOpenOption.CREATE,
            StandardOpenOption.READ,
            StandardOpenOption.WRITE
        );
        this.index = BPlusTree.open(directory);
    }

    @Override
    public synchronized void put(String key, byte[] value) throws IOException {
        long valuePos = writeEntry(ENTRY_PUT, key, value);
        index.put(key, RecordPointer.of(valuePos, value.length, false));
    }

    @Override
    public synchronized Optional<byte[]> get(String key) throws IOException {
        Optional<RecordPointer> pointer = index.get(key);
        if (pointer.isEmpty() || pointer.get().deleted()) return Optional.empty();
        RecordPointer rp = pointer.get();
        ByteBuffer valueBuffer = ByteBuffer.allocate(rp.valueSize());
        if (!readFully(rp.valuePosition(), valueBuffer)) return Optional.empty();
        return Optional.of(valueBuffer.array());
    }

    @Override
    public synchronized void delete(String key) throws IOException {
        writeEntry(ENTRY_DELETE, key, new byte[0]);
        index.put(key, RecordPointer.deletedPointer());
    }

    @Override
    public synchronized void close() throws IOException {
        try {
            index.close();
        } catch (Exception e) {
            throw new IOException(e);
        }
        channel.force(false);
        channel.close();
    }

    private long writeEntry(byte entryType, String key, byte[] value) throws IOException {
        byte[] keyBytes = key.getBytes(StandardCharsets.UTF_8);
        int keyLength = keyBytes.length;
        int valueLength = value.length;

        ByteBuffer buffer = ByteBuffer.allocate(HEADER_SIZE + keyLength + valueLength);
        buffer.put(entryType);
        buffer.putInt(keyLength);
        buffer.putInt(valueLength);
        buffer.put(keyBytes);
        buffer.put(value);
        buffer.flip();

        long recordStart = channel.size();
        channel.position(recordStart);
        while (buffer.hasRemaining()) {
            channel.write(buffer);
        }
        channel.force(false);

        return recordStart + HEADER_SIZE + keyLength;
    }

    private boolean readFully(long position, ByteBuffer buffer) throws IOException {
        while (buffer.hasRemaining()) {
            int read = channel.read(buffer, position);
            if (read < 0) {
                return false;
            }
            if (read == 0) {
                throw new IOException("Unable to read record from storage file");
            }
            position += read;
        }
        buffer.flip();
        return true;
    }
}
