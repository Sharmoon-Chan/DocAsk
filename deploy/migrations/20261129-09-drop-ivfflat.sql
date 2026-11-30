-- Task 09: exact candidate retrieval must not silently lose rows through ivfflat
-- with probes=1 when LIMIT grows to 20. Keep KB/revision filters and L2 SQL intact.
-- At tens of thousands of chunks, re-evaluate HNSW and iterative scans (pgvector 0.8+).
DROP INDEX IF EXISTS idx_chunk_bge_m3_embedding;
