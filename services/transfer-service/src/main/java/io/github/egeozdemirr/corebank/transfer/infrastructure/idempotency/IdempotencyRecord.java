package io.github.egeozdemirr.corebank.transfer.infrastructure.idempotency;

import java.util.Objects;

/**
 * What the store holds for one key. {@code ownerToken} identifies the request that claimed the key: only that request
 * may complete or release it, so a request whose lease expired cannot touch a later request's record (ADR-0006).
 */
record IdempotencyRecord(State state, String fingerprint, String ownerToken, StoredResponse response) {

    enum State {
        IN_PROGRESS,
        COMPLETED
    }

    IdempotencyRecord {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(fingerprint, "fingerprint");
        Objects.requireNonNull(ownerToken, "ownerToken");
        if ((state == State.COMPLETED) != (response != null)) {
            throw new IllegalArgumentException("A completed record, and only a completed one, has a response");
        }
    }

    static IdempotencyRecord inProgress(String fingerprint, String ownerToken) {
        return new IdempotencyRecord(State.IN_PROGRESS, fingerprint, ownerToken, null);
    }

    IdempotencyRecord completedWith(StoredResponse storedResponse) {
        return new IdempotencyRecord(State.COMPLETED, fingerprint, ownerToken,
                Objects.requireNonNull(storedResponse, "storedResponse"));
    }
}
