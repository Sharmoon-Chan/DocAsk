package com.kama.jchatmind.models;

import java.util.Objects;

/** Safe diagnostics only. Never retain a provider/transport exception as cause. */
public final class RerankException extends RuntimeException {
    public enum Reason { TIMEOUT, PROVIDER_ERROR, INVALID_RESPONSE, UNSUPPORTED_PROTOCOL }

    private final Reason reason;
    private final Integer httpStatus;
    private final long latencyMs;

    public RerankException(Reason reason, Integer httpStatus, long latencyMs) {
        super("Rerank failed: " + Objects.requireNonNull(reason, "reason is required"), null);
        if (latencyMs < 0) throw new IllegalArgumentException("latency must be non-negative");
        this.reason = reason;
        this.httpStatus = httpStatus;
        this.latencyMs = latencyMs;
    }

    public Reason reason() { return reason; }
    public Integer httpStatus() { return httpStatus; }
    public long latencyMs() { return latencyMs; }
}
