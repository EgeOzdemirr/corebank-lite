package io.github.egeozdemirr.corebank.transfer.infrastructure.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.transfer.infrastructure.crypto.FieldProtectionException;
import io.github.egeozdemirr.corebank.transfer.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.transfer.support.RedisContainerConfiguration;
import io.github.egeozdemirr.corebank.transfer.support.RedisTestContainer;
import io.github.egeozdemirr.corebank.transfer.support.TestTransfers;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.sync.RedisCommands;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The Lua scripts against Redis as docker-compose.yml runs it (TLS, ACL): atomic claim, only the owner of the lease
 * may write (ADR-0006), and the fingerprint and response are stored sealed to their key (ADR-0014). Keys and expiry
 * times are read with the read-only inspector user: transfer-service's own user may not run TTL or EXISTS.
 */
@SpringBootTest
@Import({PostgresContainerConfiguration.class, RedisContainerConfiguration.class})
class RedisIdempotencyStoreIT {

    private static final Duration LEASE = Duration.ofSeconds(60);
    private static final Duration SHORT_LEASE = Duration.ofMillis(150);
    private static final Duration RETENTION = Duration.ofHours(24);
    private static final String BENEFICIARY = "Mehmet Demir";
    private static final StoredResponse CREATED = new StoredResponse(201, Map.of("Location", "/api/v1/transfers/1"),
            ("{\"status\":\"POSTED\",\"targetIban\":\"" + TestTransfers.TARGET_IBAN + "\",\"beneficiaryName\":\""
                    + BENEFICIARY + "\"}").getBytes(StandardCharsets.UTF_8));

    @Autowired
    private IdempotencyStore store;

    @Autowired
    private StringRedisTemplate redis;

    @Autowired
    private RedisTestContainer redisContainer;

    @Autowired
    private JsonMapper jsonMapper;

    private StatefulRedisConnection<String, String> inspectorConnection;
    private RedisCommands<String, String> inspector;

    @BeforeEach
    void connectInspector() {
        inspectorConnection = redisContainer.inspector();
        inspector = inspectorConnection.sync();
    }

    @AfterEach
    void closeInspector() {
        inspectorConnection.close();
    }

    @Test
    void firstClaimWinsAndLaterClaimsSeeTheRecord() {
        String key = newKey();
        IdempotencyRecord first = IdempotencyRecord.inProgress("fingerprint-a", "token-a");

        assertThat(store.claim(key, first, LEASE)).isEmpty();
        assertThat(store.claim(key, IdempotencyRecord.inProgress("fingerprint-b", "token-b"), LEASE)).contains(first);
        assertThat(inspector.ttl(key)).isBetween(1L, LEASE.toSeconds());
    }

    @Test
    void ownerCompletesTheRecordForTheRetentionPeriod() {
        String key = newKey();
        IdempotencyRecord inProgress = IdempotencyRecord.inProgress("fingerprint-a", "token-a");
        store.claim(key, inProgress, LEASE);

        assertThat(store.complete(key, inProgress.completedWith(CREATED), RETENTION)).isTrue();

        assertThat(store.claim(key, IdempotencyRecord.inProgress("fingerprint-a", "token-b"), LEASE))
                .contains(inProgress.completedWith(CREATED));
        assertThat(inspector.ttl(key)).isGreaterThan(RETENTION.minusMinutes(1).toSeconds());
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

        assertThat(inspector.exists(key)).isZero();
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
        assertThat(inspector.exists(key)).isZero();
    }

    /**
     * The Lua scripts must still read the state and owner token; nothing else is readable. The value holds neither the
     * IBAN nor the name of the stored response, nor the fingerprint.
     */
    @Test
    void rawValue_showsOnlyStateAndOwnerToken() {
        String key = newKey();
        IdempotencyRecord inProgress = IdempotencyRecord.inProgress("fingerprint-a", "token-a");
        store.claim(key, inProgress, LEASE);
        store.complete(key, inProgress.completedWith(CREATED), RETENTION);

        String raw = inspector.get(key);
        JsonNode stored = jsonMapper.readTree(raw);

        assertThat(stored.get("state").asString()).isEqualTo("COMPLETED");
        assertThat(stored.get("ownerToken").asString()).isEqualTo("token-a");
        assertThat(stored.propertyNames()).containsExactlyInAnyOrder("state", "ownerToken", "sealed");
        assertThat(raw).doesNotContain(TestTransfers.TARGET_IBAN, BENEFICIARY, "fingerprint-a", "POSTED",
                "/api/v1/transfers/1");
    }

    /** A sealed part is bound to its key: a record copied under another key cannot be read, so it is never replayed. */
    @Test
    void recordCopiedToAnotherKey_cannotBeRead() {
        String original = newKey();
        IdempotencyRecord inProgress = IdempotencyRecord.inProgress("fingerprint-a", "token-a");
        store.claim(original, inProgress, LEASE);
        store.complete(original, inProgress.completedWith(CREATED), RETENTION);
        String copy = newKey();
        redis.opsForValue().set(copy, inspector.get(original), RETENTION);

        assertThatThrownBy(() -> store.claim(copy, IdempotencyRecord.inProgress("fingerprint-a", "token-b"), LEASE))
                .isInstanceOf(FieldProtectionException.class)
                .hasMessageContaining("redis.idempotency_record")
                .hasMessageNotContaining(TestTransfers.TARGET_IBAN);
    }

    private static String newKey() {
        return IdempotencyInterceptor.KEY_PREFIX + UUID.randomUUID();
    }
}
