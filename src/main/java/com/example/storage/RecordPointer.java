package com.example.storage;

public record RecordPointer(long valuePosition, int valueSize, boolean deleted) {
    public static RecordPointer deletedPointer() {
        return new RecordPointer(-1L, 0, true);
    }

    public static RecordPointer of(long valuePosition, int valueSize, boolean deleted) {
        return new RecordPointer(valuePosition, valueSize, deleted);
    }
}
