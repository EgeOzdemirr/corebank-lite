package io.github.egeozdemirr.corebank.gateway.infrastructure.ratelimit;

import io.github.egeozdemirr.corebank.gateway.infrastructure.context.ProblemResponses;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.net.InetAddress;
import java.util.List;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.security.autoconfigure.actuate.web.reactive.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import reactor.core.Disposable;
import reactor.core.Disposables;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;

/**
 * The limits of ADR-0015: one per client address for every request, before the token is checked, and two per user as
 * route filters; the routes decide which of those a request counts against.
 */
@Configuration
@EnableConfigurationProperties({RateLimitProperties.class, ClientAddressProperties.class})
public class RateLimitConfig {

    public static final String CLIENT_ADDRESS = "client-address";
    public static final String STANDARD = "standard";
    public static final String TRANSFER_WRITE = "transfer-write";

    /**
     * Requests let through without a limit check because Redis did not answer, per limit (ADR-0015, ADR-0018). Created
     * with the limiter, so the series exists at zero and its first increase is seen.
     */
    static final String FAIL_OPEN_METER = "corebank.gateway.rate.limit.fail.open";

    /** Spring Cloud Gateway's token bucket script; the bean is defined by its Redis auto-configuration. */
    private static final String SCRIPT_BEAN = "redisRequestRateLimiterScript";

    @Bean
    ClientAddressRateLimitFilter clientAddressRateLimit(ReactiveStringRedisTemplate redis,
                                                        @Qualifier(SCRIPT_BEAN) RedisScript<List<Long>> script,
                                                        RateLimitProperties limits, TrustedProxies trustedProxies,
                                                        ProblemResponses problems, MeterRegistry meters) {
        return new ClientAddressRateLimitFilter(limiter(redis, script, CLIENT_ADDRESS, limits.clientAddress(), meters),
                new ClientAddressResolver(trustedProxies), EndpointRequest.toAnyEndpoint(), problems);
    }

    @Bean
    UserRateLimitFilter standardRateLimit(ReactiveStringRedisTemplate redis,
                                          @Qualifier(SCRIPT_BEAN) RedisScript<List<Long>> script,
                                          RateLimitProperties limits, ProblemResponses problems,
                                          MeterRegistry meters) {
        return new UserRateLimitFilter(limiter(redis, script, STANDARD, limits.standard(), meters), problems);
    }

    @Bean
    UserRateLimitFilter transferWriteRateLimit(ReactiveStringRedisTemplate redis,
                                               @Qualifier(SCRIPT_BEAN) RedisScript<List<Long>> script,
                                               RateLimitProperties limits, ProblemResponses problems,
                                               MeterRegistry meters) {
        return new UserRateLimitFilter(limiter(redis, script, TRANSFER_WRITE, limits.transferWrite(), meters),
                problems);
    }

    @Bean
    TrustedProxies trustedProxies(ClientAddressProperties properties) {
        return new TrustedProxies(properties.trustedProxies(), InetAddress::getAllByName);
    }

    /** Resolves the trusted proxies' host names now and then again at the interval, off the event loop (DNS blocks). */
    @Bean(destroyMethod = "dispose")
    Disposable trustedProxyLookups(TrustedProxies trustedProxies, ClientAddressProperties properties) {
        if (!trustedProxies.hasHostNames()) {
            return Disposables.disposed();
        }
        trustedProxies.lookUpHostNames();
        return Flux.interval(properties.proxyLookupInterval(), Schedulers.boundedElastic())
                .subscribe(tick -> trustedProxies.lookUpHostNames());
    }

    private static TokenBucketLimiter limiter(ReactiveStringRedisTemplate redis, RedisScript<List<Long>> script,
                                              String name, RateLimitProperties.Limit limit, MeterRegistry meters) {
        return new TokenBucketLimiter(redis, script, name, limit, failOpenCounter(meters, name));
    }

    private static Counter failOpenCounter(MeterRegistry meters, String limit) {
        return Counter.builder(FAIL_OPEN_METER)
                .description("Requests let through without a rate limit check because Redis did not answer")
                .tag("limit", limit)
                .register(meters);
    }
}
