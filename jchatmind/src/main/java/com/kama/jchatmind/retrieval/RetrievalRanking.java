package com.kama.jchatmind.retrieval;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.kama.jchatmind.models.RerankException;

/** Numeric validation on read; producer factories own the current pipeline's combination rules. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record RetrievalRanking(String pipeline, String reranker, int candidates, Long latencyMs,
                               Double topScore, String reason) {
    public RetrievalRanking {
        if (candidates < 0 || latencyMs != null && latencyMs < 0) {
            throw new IllegalArgumentException("ranking counts and latency must be non-negative");
        }
        if (topScore != null && !Double.isFinite(topScore)) {
            throw new IllegalArgumentException("topScore must be finite");
        }
    }

    public static RetrievalRanking applied(int candidates, long latencyMs, double topScore) {
        requireCandidates(candidates);
        return new RetrievalRanking("vector", "APPLIED", candidates, latencyMs, topScore, null);
    }

    public static RetrievalRanking fallback(int candidates, long latencyMs, RerankException.Reason reason) {
        requireCandidates(candidates);
        if (reason == null) throw new IllegalArgumentException("fallback reason is required");
        return new RetrievalRanking("vector", "FALLBACK", candidates, latencyMs, null, reason.name());
    }

    public static RetrievalRanking off(int candidates) {
        return new RetrievalRanking("vector", "OFF", candidates, null, null, null);
    }

    private static void requireCandidates(int candidates) {
        if (candidates <= 0) throw new IllegalArgumentException("applied and fallback require candidates");
    }
}
