package io.github.egeozdemirr.corebank.gateway.infrastructure.refusal;

import java.time.Instant;

/** The requests without a valid token refused on one path template with one status, from the first to the last. */
record RefusalSummary(String pathTemplate, int status, int count, Instant firstRefusedAt, Instant lastRefusedAt) {

    static RefusalSummary of(RefusedRequest request) {
        return new RefusalSummary(request.pathTemplate(), request.status(), 1, request.refusedAt(),
                request.refusedAt());
    }

    /** Requests finish on several threads, so a later call may be about an earlier refusal. */
    RefusalSummary plus(RefusalSummary other) {
        return new RefusalSummary(pathTemplate, status, Math.addExact(count, other.count),
                firstRefusedAt.isBefore(other.firstRefusedAt) ? firstRefusedAt : other.firstRefusedAt,
                lastRefusedAt.isAfter(other.lastRefusedAt) ? lastRefusedAt : other.lastRefusedAt);
    }
}
