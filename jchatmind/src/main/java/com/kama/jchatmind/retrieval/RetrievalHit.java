package com.kama.jchatmind.retrieval;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * 一条检索命中（契约 §2）。{@code metric} 固定为 {@code "l2"}，{@code distance} 是有限非负的 L2 距离，
 * 越小越近，<b>不是概率，也不能用 1 - distance 冒充置信度</b>。
 */
@JsonPropertyOrder({"citationId", "chunkId", "kbId", "rank", "content", "source", "indexVersion",
        "indexRevision", "metric", "distance", "rerankScore"})
public record RetrievalHit(
        String citationId,
        String chunkId,
        String kbId,
        int rank,
        String content,
        SourceLocation source,
        String indexVersion,
        String indexRevision,
        String metric,
        double distance,
        @JsonInclude(JsonInclude.Include.NON_NULL) Double rerankScore) {

    public static final String METRIC_L2 = "l2";

    public RetrievalHit(String citationId, String chunkId, String kbId, int rank, String content,
                        SourceLocation source, String indexVersion, String indexRevision, String metric,
                        double distance) {
        this(citationId, chunkId, kbId, rank, content, source, indexVersion, indexRevision, metric, distance, null);
    }

    public RetrievalHit {
        if (rank < 1) {
            throw new IllegalArgumentException("rank starts at 1");
        }
        if (!Double.isFinite(distance) || distance < 0) {
            throw new IllegalArgumentException("distance must be a finite non-negative L2 distance");
        }
        if (rerankScore != null && !Double.isFinite(rerankScore)) {
            throw new IllegalArgumentException("rerankScore must be finite");
        }
        metric = METRIC_L2;
    }
}
