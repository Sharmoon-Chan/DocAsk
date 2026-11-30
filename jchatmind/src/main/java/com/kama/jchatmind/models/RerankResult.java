package com.kama.jchatmind.models;

import java.util.List;

/** Complete batch only; indices reference the original candidate order, not response positions. */
public record RerankResult(List<RerankScore> scores, long latencyMs) {
    public RerankResult {
        if (scores == null || latencyMs < 0) throw new IllegalArgumentException("invalid rerank result");
        scores = List.copyOf(scores);
        boolean[] seen = new boolean[scores.size()];
        for (RerankScore score : scores) {
            if (score.index() >= seen.length || seen[score.index()]) {
                throw new IllegalArgumentException("rerank indices must cover the full batch once");
            }
            seen[score.index()] = true;
        }
    }

    public record RerankScore(int index, double relevanceScore) {
        public RerankScore {
            if (index < 0 || !Double.isFinite(relevanceScore)) {
                throw new IllegalArgumentException("invalid rerank index or score");
            }
        }
    }
}
