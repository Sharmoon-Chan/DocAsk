"""Pure RRF shared with the Java contract; Python 3.7, no I/O or retrieval."""


def rrf_fuse(vector, keyword, rrf_k):
    """Fuse {chunkId, rank, distance, ...} rows; vector payload wins overlap.

    Ranks are explicit positive integers assigned from each SQL result order.
    Returned dictionaries are the original rows; inputs and payloads are untouched.
    """
    if not isinstance(rrf_k, int) or isinstance(rrf_k, bool) or rrf_k < 1:
        raise ValueError("rrf_k must be positive")
    merged = {}
    for lane, candidates in enumerate((vector, keyword)):
        seen = set()
        for candidate in candidates:
            chunk_id = candidate.get("chunkId")
            rank = candidate.get("rank")
            if (not isinstance(chunk_id, str) or not chunk_id.strip()
                    or not isinstance(rank, int) or isinstance(rank, bool) or rank < 1):
                raise ValueError("invalid fusion candidate")
            if chunk_id in seen:
                raise ValueError("duplicate fusion candidate")
            seen.add(chunk_id)
            if chunk_id not in merged:
                merged[chunk_id] = [candidate, 0.0, float("inf"), float("inf")]
            entry = merged[chunk_id]
            entry[1] += 1.0 / (float(rrf_k) + rank)
            entry[2 + lane] = rank
    ordered = sorted(merged.values(), key=lambda row: (-row[1], row[2], row[3], row[0]["chunkId"]))
    return [row[0] for row in ordered]
