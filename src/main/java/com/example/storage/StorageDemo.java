package com.example.storage;

import java.nio.file.Path;
import java.nio.charset.StandardCharsets;

public final class StorageDemo {
    private StorageDemo() {
    }

    public static void main(String[] args) throws Exception {
        Path directory = args.length > 0 ? Path.of(args[0]) : Path.of("storage-data");

        try (StorageEngine storage = StorageEngine.open(directory)) {
            storage.put("hello", "world".getBytes(StandardCharsets.UTF_8));
            System.out.println(storage.get("hello").map(bytes -> new String(bytes, StandardCharsets.UTF_8)).orElse("<missing>"));
            storage.delete("hello");
            System.out.println(storage.get("hello").isPresent() ? "present" : "deleted");
        }
        catch (Exception e) {
            e.printStackTrace();
        }
        
    }
}
