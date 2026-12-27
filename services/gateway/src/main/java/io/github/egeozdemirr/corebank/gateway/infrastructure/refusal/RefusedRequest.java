package io.github.egeozdemirr.corebank.gateway.infrastructure.refusal;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * One request answered 401 or 403, whoever refused it: the gateway or a service behind it. Holds what the audit trail
 * may keep (ADR-0036): ids, codes and a time, never the token, the body, the address or the path as it was sent.
 *
 * @param user the token's user, or null if the request had no valid token
 */
record RefusedRequest(String user, String method, String pathTemplate, int status, String correlationId,
                      Instant refusedAt) {

    RefusedRequest {
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(pathTemplate, "pathTemplate");
        Objects.requireNonNull(correlationId, "correlationId");
        Objects.requireNonNull(refusedAt, "refusedAt");
    }

    /** Empty if no valid token says who asked: whatever such a request claims about itself is not recorded. */
    Optional<String> knownUser() {
        return Optional.ofNullable(user);
    }
}
