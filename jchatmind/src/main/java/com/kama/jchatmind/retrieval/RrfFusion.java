package com.kama.jchatmind.retrieval;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Pure RRF over explicit one-based ranks; never mutates candidates or their original distances. */
public final class RrfFusion {
    private RrfFusion() { }

    public record RankedCandidate(ScoredChunk chunk, int rank) {
        public RankedCandidate {
            if (chunk == null || chunk.getId() == null || chunk.getId().isBlank() || rank < 1) {
                throw new IllegalArgumentException("invalid fusion candidate");
            }
        }
    }

    public static List<ScoredChunk> fuse(List<RankedCandidate> vector, List<RankedCandidate> keyword, int rrfK) {
        if (rrfK < 1) throw new IllegalArgumentException("rrfK must be positive");
        Map<String, Entry> merged = new HashMap<>();
        // Fixed addition order is part of the shared Java/Python contract.
        add(merged, vector, rrfK, true);
        add(merged, keyword, rrfK, false);
        return merged.values().stream().sorted(Comparator.comparingDouble((Entry row) -> row.score).reversed()
                        .thenComparingLong(row -> row.vectorRank).thenComparingLong(row -> row.keywordRank)
                        .thenComparing(row -> row.chunk.getId()))
                .map(row -> row.chunk).toList();
    }

    private static void add(Map<String, Entry> merged, List<RankedCandidate> candidates, int rrfK, boolean vector) {
        Set<String> seen = new HashSet<>();
        for (RankedCandidate candidate : candidates) {
            String id = candidate.chunk().getId();
            if (!seen.add(id)) throw new IllegalArgumentException("duplicate fusion candidate");
            Entry entry = merged.computeIfAbsent(id, ignored -> new Entry(candidate.chunk()));
            entry.score += 1.0 / ((double) rrfK + candidate.rank());
            if (vector) entry.vectorRank = candidate.rank();
            else entry.keywordRank = candidate.rank();
        }
    }

    private static final class Entry {
        private final ScoredChunk chunk;
        private double score;
        private long vectorRank = Long.MAX_VALUE;
        private long keywordRank = Long.MAX_VALUE;

        private Entry(ScoredChunk chunk) { this.chunk = chunk; }
    }
}
