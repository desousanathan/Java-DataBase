package com.example.storage;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NioStorageEngineTest {
    @TempDir
    Path tempDir;

    @Test
    void storesAndLoadsValues() throws Exception {
        try (StorageEngine storage = StorageEngine.open(tempDir)) {
            storage.put("alpha", "one".getBytes(StandardCharsets.UTF_8));
            storage.put("beta", "two".getBytes(StandardCharsets.UTF_8));

            assertArrayEquals("one".getBytes(StandardCharsets.UTF_8), storage.get("alpha").orElseThrow());
            assertArrayEquals("two".getBytes(StandardCharsets.UTF_8), storage.get("beta").orElseThrow());
        }
    }

    @Test
    void rebuildsIndexOnStartup() throws Exception {
        try (StorageEngine storage = StorageEngine.open(tempDir)) {
            storage.put("persisted", "value".getBytes(StandardCharsets.UTF_8));
        }

        try (StorageEngine storage = StorageEngine.open(tempDir)) {
            assertEquals("value", new String(storage.get("persisted").orElseThrow(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void deleteRemovesValue() throws Exception {
        try (StorageEngine storage = StorageEngine.open(tempDir)) {
            storage.put("gone", "value".getBytes(StandardCharsets.UTF_8));
            storage.delete("gone");
            assertFalse(storage.get("gone").isPresent());
        }
    }
}
