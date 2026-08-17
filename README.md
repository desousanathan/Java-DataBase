# On-Disk B+ Tree Design for DataBase Project

This README documents a focused plan to evolve the existing append-only storage into a proper on-disk B+ tree supporting low-latency point and range queries. It summarizes goals, on-disk formats, core components, APIs, durability and concurrency decisions, test strategy, and an incremental milestone roadmap.

---

## Goals

- Provide low-latency point lookups and efficient range scans.
- Integrate with the current append-only data storage (use value pointers to data segments).
- Support durability, crash-recovery, and reasonable concurrency.
- Be incremental: start with a simple correct implementation, then optimize.

## High-level architecture

- Storage is split into:
  - Append-only data segments (existing log/segments) storing raw values.
  - A B+ tree index stored in fixed-size pages on disk.
  - A small metadata area (meta page) with root page id, freelist head, version, checksum.
  - An optional WAL for safe metadata/page updates (see Durability).

## On-disk formats

- Page size: 4 KiB–16 KiB (configurable). Pages are the atomic unit of storage for the B+ tree.
- Page header (fixed-size):
  - Magic/version (u32)
  - Page type (internal/leaf/meta/free) (u8)
  - Key count (u16 or u32)
  - Parent page id (u64)
  - Sibling pointer (u64) — for leaves (doubly-linked optional)
  - Checksum (u32/64)

- Internal page body: ordered list of keys and child page IDs.
- Leaf page body: ordered list of keys and value-pointers (segment-id + offset + length) or inline small values.
- Keys: UTF-8 byte arrays with length prefix. Consider fixed maximum key size or use overflow pages for very large keys.

## Page manager & allocation

- Meta page holds:
  - Root page id
  - Page size
  - Freelist pointer(s)
  - Format version
  - Checksum
- Page allocator: allocate new pages from freelist or append to file(s).
- Free/Recycle: pages freed by splits/merges added to freelist.

## Buffer cache

- LRU (or CLOCK) in-memory cache of pages with dirty tracking.
- Evict flushes dirty pages to disk (channel.force as configured).
- Expose a configurable max cache size (# pages).

## B+ tree operations

- Search (get): walk internal nodes from root using binary/linear search per page, then read leaf for key.
- Insert (put): insert into leaf, split if overflow, propagate splits up to root.
- Delete: remove key from leaf, optionally merge/redistribute if underflow.
- Range scan: iterate across leaf siblings in order.
- Bulk load: optional faster tree building for large batch inserts.

## Concurrency model

Start simple, then evolve:
- Phase 1 (simplest): single-writer, multi-reader. Global write lock; readers can proceed without write lock using immutable pages or read locking.
- Phase 2: coarse-grained page-level locks (read/write per page) allowing concurrent readers and smaller critical sections for writers.
- For full concurrency: optimistic/snapshot reads or MVCC layering.

## Durability & crash recovery

Two safe options (pick one to start):
1. WAL-first approach (recommended for correctness):
   - Append intent records to WAL before modifying B+ pages/meta.
   - On checkpoint, flush pages and advance WAL checkpoint.
   - On recovery, replay WAL then validate checksums.
2. Atomic page writes + atomic meta update:
   - Write new pages and flush them.
   - Atomically update meta page with new root and flush.
   - Use checksums and versioning to detect partial writes.

- Always include per-page checksums and format versions to detect corruption.
- Provide a repair/validate tool to scan and report/fix inconsistencies.

## Integration with existing append-only storage

- Leaf entries store (segment-id, offset, length) pointing to the existing data log rather than duplicating values.
- For small values, allow inline storage in leaf pages to reduce seeks.
- Compaction: when data segments are compacted, the tree must be updated with new pointers (coordinated during compaction checkpoint).

## API design

Public API (Java interface proposals):
- open(Path dir, Options opts)
- close()
- put(String key, byte[] value)
- Optional<byte[]> get(String key)
- delete(String key)
- scan(String startKey, String endKey): Iterator<Entry<String, byte[]>> or streaming callback
- bulkPut(Map<String,byte[]>)
- checkpoint()/compact()
- stats()/metrics()

Design notes:
- Keep API synchronous and blocking initially.
- Later offer async/non-blocking variants.

## Testing and validation

Essential tests:
- Unit tests for page encoding/decoding, checksum validation.
- B+ tree correctness tests: insert sequence causing splits, deletes causing merges/redistribution, root split/merge.
- Persistence tests: build tree, close, reopen, verify contents.
- Crash-simulation tests: interrupt during write/WAL/meta update; verify recovery.
- Concurrency tests for chosen concurrency model.
- Performance tests (microbenchmarks) for point lookups and range scans.

## Monitoring & Ops

- Add logging for compaction, splits, merges, and errors.
- Basic metrics: #pages, cache hits/misses, writes/sec, compaction time.
- Provide a CLI or HTTP diagnostic endpoint to inspect meta and freelist.

## Milestones & timeline (suggested)

Week 0 — Spec & prototypes
- Finalize page layout and metadata format.
- Small reference encoder/decoder tests.

Week 1 — Page manager + storage
- Implement page allocation, meta page, freelist, and page read/write with checksum.
- Add unit tests for page encoding/decoding.

Week 2 — Basic B+ tree core
- Implement in-memory B+ node structures backed by on-disk pages.
- Implement search/insert/split, simple delete (no merge yet).
- Add unit tests for split scenarios and persistence across restart.

Week 3 — Deletion, merging, and scans
- Implement delete with merge/redistribute and leaf sibling pointers for scans.
- Implement range scan iterator.

Week 4 — Buffer cache & durability
- Add page cache (LRU) and dirty tracking.
- Implement WAL or atomic meta update for durability and recovery.
- Add crash-recovery tests and repair tools.

Week 5 — Concurrency & integration
- Add writer lock, reader support, and page-level locks if needed.
- Integrate leaf pointers with existing data segments; implement small-value inlining.

Week 6 — Compaction, benchmarks & docs
- Implement segment compaction workflow and update pointers atomically.
- Run performance benchmarks and tune parameters.
- Finalize docs and add examples.

## Next steps (practical immediate work items)

- Finalize exact on-disk header and page layout (decide sizes/types and checksum algorithm).
- Choose durability strategy (WAL-first recommended for correctness).
- Draft the public Java API and add initial unit tests for page encoding.

## Risks & trade-offs

- Complex concurrency or full MVCC increases implementation time.
- WAL + page cache increases code complexity but simplifies recovery correctness.
- Inline small values improve point read latency but complicate compaction and page packing.

## References

- "The Design and Implementation of Modern Columnar Storage" (concepts for segments and compaction).
- RocksDB, LevelDB, SQLite (B-Tree internals), and academic papers on B+ tree variants.

---

If a narrower artifact is desired (detailed on-disk byte layout, Java module/package layout, or specific class/interface sketches), specify which and a follow-up focused plan will be prepared.
