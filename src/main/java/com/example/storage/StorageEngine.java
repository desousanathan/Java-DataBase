package com.example.storage;

import java.io.Closeable;
import java.io.IOException;
import java.util.Optional;


public interface StorageEngine extends Closeable {

    void put(String key, byte[] value) throws IOException;

    Optional<byte[]> get(String key) throws IOException;

    void delete(String key) throws IOException;
    @Override
    void close() throws IOException;

    static StorageEngine open(java.nio.file.Path directory) throws IOException {
        return new NioStorageEngine(directory);
    }
}