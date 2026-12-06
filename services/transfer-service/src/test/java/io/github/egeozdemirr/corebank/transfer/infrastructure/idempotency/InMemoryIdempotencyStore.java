package io.github.egeozdemirr.corebank.transfer.infrastructure.idempotency;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.dao.DataAccessResourceFailureException;

/**
 * Fake of the idempotency store with the same rules as the Redis scripts (claim or return, owner-checked complete
 * and release), without expiry. It can be switched off to act like an unreachable store.
 */
public final class InMemoryIdempotencyStore implements IdempotencyStore {

    private final Map<String, IdempotencyRecord> records = new ConcurrentHashMap<>();
    private volatile boolean unreachable;

    public void makeUnreachable() {
        unreachable = true;
    }

    public void reset() {
        records.clear();
        unreachable = false;
    }

    public int size() {
        return records.size();
    }

    /** The store keys in use, as Redis would hold them. */
    Set<String> storeKeys() {
        return Set.copyOf(records.keySet());
    }

    /** Puts a request in progress under {@code storeKey}, as if another request were running with that key. */
    void holdInProgress(String storeKey, String fingerprint) {
        records.put(storeKey, IdempotencyRecord.inProgress(fingerprint, "another-request"));
    }

    @Override
    public synchronized Optional<IdempotencyRecord> claim(String key, IdempotencyRecord inProgress, Duration lease) {
        failIfUnreachable();
        IdempotencyRecord existing = records.putIfAbsent(key, inProgress);
        return Optional.ofNullable(existing);
    }

    @Override
    public synchronized boolean complete(String key, IdempotencyRecord completed, Duration retention) {
        failIfUnreachable();
        IdempotencyRecord current = records.get(key);
        boolean owned = isOwnedInProgress(current, completed.ownerToken());
        if (owned) {
            records.put(key, completed);
        }
        return owned;
    }

    @Override
    public synchronized boolean release(String key, String ownerToken) {
        failIfUnreachable();
        boolean owned = isOwnedInProgress(records.get(key), ownerToken);
        if (owned) {
            records.remove(key);
        }
        return owned;
    }

    private static boolean isOwnedInProgress(IdempotencyRecord current, String ownerToken) {
        return current != null && current.state() == IdempotencyRecord.State.IN_PROGRESS
                && current.ownerToken().equals(ownerToken);
    }

    private void failIfUnreachable() {
        if (unreachable) {
            throw new DataAccessResourceFailureException("idempotency store switched off in this test");
        }
    }
}
