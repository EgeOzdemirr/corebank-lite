package io.github.egeozdemirr.corebank.transfer.infrastructure.idempotency;

import java.time.Duration;
import java.util.Optional;

/**
 * Remembers requests by idempotency key. Every operation is atomic. Implementations throw a
 * {@code DataAccessException} when the store cannot be reached; the caller then refuses the request (fail closed).
 */
interface IdempotencyStore {

    /**
     * Claims {@code key} with an in-progress record that expires after {@code lease}. Returns empty if this call
     * claimed it, or the record that is already there.
     */
    Optional<IdempotencyRecord> claim(String key, IdempotencyRecord inProgress, Duration lease);

    /**
     * Replaces the in-progress record by {@code completed}, kept for {@code retention}, but only if the key is still
     * held by {@code completed.ownerToken()}. Returns false, and changes nothing, if the lease was lost.
     */
    boolean complete(String key, IdempotencyRecord completed, Duration retention);

    /** Deletes the key if it is still held in progress by {@code ownerToken}; returns false otherwise. */
    boolean release(String key, String ownerToken);
}
