package io.github.egeozdemirr.corebank.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.gateway.infrastructure.ratelimit.TokenBucketLimiter;
import io.github.egeozdemirr.corebank.gateway.support.RedisTestContainer;
import io.lettuce.core.RedisCommandExecutionException;
import io.lettuce.core.ScriptOutputType;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The gateway's Redis user as infra/redis/start-redis.sh creates it (ADR-0015): its own key prefix only, only the
 * commands of the token bucket script. It can neither read nor change transfer-service's idempotency records, and
 * transfer-service cannot touch the rate limit buckets.
 */
class GatewayRedisAccessControlIT {

    private static final String OWN_KEY = TokenBucketLimiter.KEY_PREFIX + "{standard:access-control}.tokens";
    private static final String CLIENT_ADDRESS_KEY = TokenBucketLimiter.KEY_PREFIX + "{client-address:10.1.2.3}.tokens";
    private static final String IDEMPOTENCY_KEY = "corebank:transfer-service:idempotency:access-control";
    private static final String GET_SCRIPT = "return redis.call('GET', KEYS[1])";
    private static final String SET_SCRIPT = "return redis.call('SET', KEYS[1], 'value')";
    private static final long EXPIRY_SECONDS = 60;

    private static final RedisTestContainer REDIS = new RedisTestContainer();

    @BeforeAll
    static void startRedis() {
        REDIS.start();
    }

    @AfterAll
    static void stopRedis() {
        REDIS.stop();
    }

    @Test
    void gatewayUser_usesItsOwnKeysWithTheScriptsCommands() {
        REDIS.asGateway(redis -> {
            assertThat(redis.setex(OWN_KEY, EXPIRY_SECONDS, "3")).isEqualTo("OK");
            assertThat(redis.get(OWN_KEY)).isEqualTo("3");
            assertThat(redis.<String>eval(GET_SCRIPT, ScriptOutputType.VALUE, OWN_KEY)).isEqualTo("3");
            assertThat(redis.time()).hasSize(2);
            // The limit per client address keeps its buckets under the same prefix (ADR-0015).
            assertThat(redis.setex(CLIENT_ADDRESS_KEY, EXPIRY_SECONDS, "3")).isEqualTo("OK");
            assertThat(redis.get(CLIENT_ADDRESS_KEY)).isEqualTo("3");
        });
    }

    @Test
    void gatewayUser_cannotTouchIdempotencyRecords() {
        REDIS.asTransferService(redis -> assertThat(redis.set(IDEMPOTENCY_KEY, "record")).isEqualTo("OK"));

        REDIS.asGateway(redis -> {
            assertRefused(() -> redis.get(IDEMPOTENCY_KEY));
            assertRefused(() -> redis.setex(IDEMPOTENCY_KEY, EXPIRY_SECONDS, "forged"));
            assertRefused(() -> redis.del(IDEMPOTENCY_KEY));
            // Commands inside a script are checked against the same rules.
            assertRefused(() -> redis.eval(GET_SCRIPT, ScriptOutputType.VALUE, IDEMPOTENCY_KEY));
        });
        REDIS.asTransferService(redis -> assertThat(redis.get(IDEMPOTENCY_KEY)).isEqualTo("record"));
    }

    @Test
    void gatewayUser_cannotRunOtherOrDangerousCommands() {
        REDIS.asGateway(redis -> {
            assertRefused(() -> redis.set(OWN_KEY, "value"));
            // A command the user may not run is refused inside a script too, reported as a script failure.
            assertThatThrownBy(() -> redis.eval(SET_SCRIPT, ScriptOutputType.STATUS, OWN_KEY))
                    .isInstanceOf(RedisCommandExecutionException.class)
                    .hasMessageContaining("ACL failure in script").hasMessageContaining("'set' command");
            assertRefused(() -> redis.del(OWN_KEY));
            assertRefused(redis::flushall);
            assertRefused(() -> redis.keys("*"));
            assertRefused(() -> redis.scan());
            assertRefused(() -> redis.configGet("*"));
            assertRefused(() -> redis.info());
            assertRefused(() -> redis.aclList());
        });
    }

    @Test
    void transferServiceUser_cannotTouchTheRateLimitBuckets() {
        REDIS.asTransferService(redis -> {
            assertRefused(() -> redis.get(OWN_KEY));
            assertRefused(() -> redis.set(OWN_KEY, "0"));
        });
    }

    private static void assertRefused(Runnable command) {
        assertThatThrownBy(command::run).isInstanceOf(RedisCommandExecutionException.class)
                .hasMessageStartingWith("NOPERM");
    }
}
