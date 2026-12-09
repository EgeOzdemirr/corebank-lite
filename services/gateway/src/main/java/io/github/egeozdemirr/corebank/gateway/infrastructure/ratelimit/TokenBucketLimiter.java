package io.github.egeozdemirr.corebank.gateway.infrastructure.ratelimit;

import io.micrometer.core.instrument.Counter;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import reactor.core.publisher.Mono;

/**
 * One token bucket per limit and key (a user, or a client address), kept in Redis so every gateway instance shares it
 * (ADR-0015). The bucket arithmetic is Spring Cloud Gateway's own Lua script, run atomically in Redis with Redis's
 * clock; it gives each bucket a lifetime of twice its refill time, and Redis keeps nothing on disk.
 *
 * <p>If Redis cannot answer, the request is let through, a WARN line says so and a counter counts it (fail open,
 * alarmed in ADR-0018's rules). The limiter protects the services from load; it is not what stops a payment twice: that
 * is the idempotency store, which fails closed (ADR-0006).
 */
public final class TokenBucketLimiter {

    /** Every key of the gateway in Redis starts with this; the gateway's ACL user may touch nothing else. */
    public static final String KEY_PREFIX = "corebank:gateway:rate-limit:";

    private static final Logger LOG = LoggerFactory.getLogger(TokenBucketLimiter.class);
    /** The script reads Redis's clock when no time is given, so all instances count with one clock. */
    private static final String REDIS_TIME = "";
    private static final String TOKENS_PER_REQUEST = "1";
    private static final long ALLOWED = 1L;

    private final ReactiveStringRedisTemplate redis;
    private final RedisScript<List<Long>> script;
    private final String name;
    private final RateLimitProperties.Limit limit;
    private final Counter requestsLetThrough;

    /**
     * @param requestsLetThrough counts the requests let through unchecked because Redis did not answer
     */
    public TokenBucketLimiter(ReactiveStringRedisTemplate redis, RedisScript<List<Long>> script, String name,
                           RateLimitProperties.Limit limit, Counter requestsLetThrough) {
        this.redis = Objects.requireNonNull(redis, "redis");
        this.script = Objects.requireNonNull(script, "script");
        this.name = Objects.requireNonNull(name, "name");
        this.limit = Objects.requireNonNull(limit, "limit");
        this.requestsLetThrough = Objects.requireNonNull(requestsLetThrough, "requestsLetThrough");
    }

    /** Takes one request from the key's bucket; emits whether the request may pass. */
    public Mono<Boolean> tryAcquire(String key) {
        // The braces make both keys of one bucket land in one Redis Cluster slot, which a script needs.
        String bucket = KEY_PREFIX + "{" + name + ":" + key + "}";
        return redis.execute(script, List.of(bucket + ".tokens", bucket + ".timestamp"),
                        List.of(Integer.toString(limit.replenishRate()), Integer.toString(limit.burstCapacity()),
                                REDIS_TIME, TOKENS_PER_REQUEST))
                .next()
                .map(result -> result.getFirst() == ALLOWED)
                .onErrorResume(failure -> {
                    LOG.warn("Rate limit not checked, request let through (fail open): limit={} errorType={}", name,
                            failure.getClass().getSimpleName());
                    requestsLetThrough.increment();
                    return Mono.just(true);
                });
    }

    public String name() {
        return name;
    }

    public RateLimitProperties.Limit limit() {
        return limit;
    }
}
