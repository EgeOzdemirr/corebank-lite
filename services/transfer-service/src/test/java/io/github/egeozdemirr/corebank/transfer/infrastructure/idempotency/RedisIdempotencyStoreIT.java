package io.github.egeozdemirr.corebank.transfer.infrastructure.idempotency;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.transfer.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.transfer.support.RedisContainerConfiguration;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;

/** The Lua scripts against a real Redis: atomic claim, and only the owner of the lease may write (ADR-0006). */
@SpringBootTest
@Import({PostgresContainerConfiguration.class, RedisContainerConfiguration.class})
class RedisIdempotencyStoreIT {

    private static final Duration LEASE = Duration.ofSeconds(60);
    private static final Duration SHORT_LEASE = Duration.ofMillis(150);
    private static final Duration RETENTION = Duration.ofHours(24);
    private static final StoredResponse CREATED = new StoredResponse(201,
            Map.of("Location", "/api/v1/transfers/1"), "{\"status\":\"POSTED\"}".getBytes(StandardCharsets.UTF_8));

    @Autowired
    private IdempotencyStore store;

    @Autowired
    private StringRedisTemplate redis;

    @Test
    void firstClaimWinsAndLaterClaimsSeeTheRecord() {
        String key = newKey();
        IdempotencyRecord first = IdempotencyRecord.inProgress("fingerprint-a", "token-a");

        assertThat(store.claim(key, first, LEASE)).isEmpty();
        assertThat(store.claim(key, IdempotencyRecord.inProgress("fingerprint-b", "token-b"), LEASE)).contains(first);
        assertThat(redis.getExpire(key)).isBetween(1L, LEASE.toSeconds());
    }

    @Test
    void ownerCompletesTheRecordForTheRetentionPeriod() {
        String key = newKey();
        IdempotencyRecord inProgress = IdempotencyRecord.inProgress("fingerprint-a", "token-a");
        store.claim(key, inProgress, LEASE);

        assertThat(store.complete(key, inProgress.completedWith(CREATED), RETENTION)).isTrue();

        assertThat(store.claim(key, IdempotencyRecord.inProgress("fingerprint-a", "token-b"), LEASE))
                .contains(inProgress.completedWith(CREATED));
        assertThat(redis.getExpire(key)).isGreaterThan(RETENTION.minusMinutes(1).toSeconds());
    }

    @Test
    void anotherTokenCanNeitherCompleteNorRelease() {
        String key = newKey();
        IdempotencyRecord owner = IdempotencyRecord.inProgress("fingerprint-a", "token-a");
        store.claim(key, owner, LEASE);
        IdempotencyRecord intruder = IdempotencyRecord.inProgress("fingerprint-a", "token-b");

        assertThat(store.complete(key, intruder.completedWith(CREATED), RETENTION)).isFalse();
        assertThat(store.release(key, "token-b")).isFalse();
        assertThat(store.claim(key, intruder, LEASE)).contains(owner);
    }

    @Test
    void ownerReleasesTheKeySoTheRequestCanBeRetried() {
        String key = newKey();
        store.claim(key, IdempotencyRecord.inProgress("fingerprint-a", "token-a"), LEASE);

        assertThat(store.release(key, "token-a")).isTrue();

        assertThat(redis.hasKey(key)).isFalse();
    }

    /** A completed record is final: it cannot be released, so a retry always gets the stored response. */
    @Test
    void completedRecordCannotBeReleased() {
        String key = newKey();
        IdempotencyRecord inProgress = IdempotencyRecord.inProgress("fingerprint-a", "token-a");
        store.claim(key, inProgress, LEASE);
        store.complete(key, inProgress.completedWith(CREATED), RETENTION);

        assertThat(store.release(key, "token-a")).isFalse();
        assertThat(store.complete(key, inProgress.completedWith(CREATED), RETENTION)).isFalse();
    }

    /**
     * Request A's lease runs out while it is still working; request B claims the key. A must not overwrite B's
     * record when it finally completes, and must not delete it either.
     */
    @Test
    void requestWithAnExpiredLease_cannotTouchTheNextRequestsRecord() throws InterruptedException {
        String key = newKey();
        IdempotencyRecord requestA = IdempotencyRecord.inProgress("fingerprint", "token-a");
        IdempotencyRecord requestB = IdempotencyRecord.inProgress("fingerprint", "token-b");
        store.claim(key, requestA, SHORT_LEASE);
        Thread.sleep(SHORT_LEASE.multipliedBy(3));

        assertThat(store.claim(key, requestB, LEASE)).isEmpty();
        assertThat(store.complete(key, requestA.completedWith(CREATED), RETENTION)).isFalse();
        assertThat(store.release(key, "token-a")).isFalse();

        assertThat(store.claim(key, IdempotencyRecord.inProgress("fingerprint", "token-c"), LEASE)).contains(requestB);
        assertThat(store.complete(key, requestB.completedWith(CREATED), RETENTION)).isTrue();
    }

    @Test
    void expiredLeaseWithNobodyElse_isNotResurrectedByTheLateOwner() throws InterruptedException {
        String key = newKey();
        IdempotencyRecord late = IdempotencyRecord.inProgress("fingerprint", "token-a");
        store.claim(key, late, SHORT_LEASE);
        Thread.sleep(SHORT_LEASE.multipliedBy(3));

        assertThat(store.complete(key, late.completedWith(CREATED), RETENTION)).isFalse();
        assertThat(redis.hasKey(key)).isFalse();
    }

    private static String newKey() {
        return "test:idempotency:" + UUID.randomUUID();
    }
}
