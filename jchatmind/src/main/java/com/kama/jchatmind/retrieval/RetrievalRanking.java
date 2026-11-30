package com.kama.jchatmind.retrieval;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.kama.jchatmind.models.RerankException;

/** Numeric validation on read; producer factories own the current pipeline's combination rules. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record RetrievalRanking(String pipeline, String reranker, int candidates, Long latencyMs,
                               Double topScore, String reason, Integer keywordCandidates, String keywordStatus) {
    public RetrievalRanking(String pipeline, String reranker, int candidates, Long latencyMs,
                            Double topScore, String reason) {
        this(pipeline, reranker, candidates, latencyMs, topScore, reason, null, null);
    }

    public RetrievalRanking {
        if (candidates < 0 || latencyMs != null && latencyMs < 0) {
            throw new IllegalArgumentException("ranking counts and latency must be non-negative");
        }
        if (topScore != null && !Double.isFinite(topScore)) {
            throw new IllegalArgumentException("topScore must be finite");
        }
        if (keywordCandidates != null && keywordCandidates < 0) {
            throw new IllegalArgumentException("keywordCandidates must be non-negative");
        }
    }

    public RetrievalRanking withKeyword(String keywordStatus, Integer keywordCandidates) {
        String nextPipeline;
        if ("APPLIED".equals(keywordStatus)) {
            if (keywordCandidates == null || keywordCandidates < 0) {
                throw new IllegalArgumentException("applied keywords require a non-negative candidate count");
            }
            nextPipeline = "hybrid";
        } else if ("NO_TERMS".equals(keywordStatus) || "FALLBACK".equals(keywordStatus)) {
            if (keywordCandidates != null) {
                throw new IllegalArgumentException("unapplied keywords require an absent candidate count");
            }
            nextPipeline = "vector";
        } else {
            throw new IllegalArgumentException("invalid keyword status");
        }
        return new RetrievalRanking(nextPipeline, reranker, candidates, latencyMs, topScore, reason,
                keywordCandidates, keywordStatus);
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
