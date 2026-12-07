package io.github.egeozdemirr.corebank.gateway.infrastructure.ratelimit;

import io.github.egeozdemirr.corebank.gateway.infrastructure.context.ProblemResponses;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

/** The two per-user limits of ADR-0015 as route filters; the routes decide which one a request counts against. */
@Configuration
@EnableConfigurationProperties(RateLimitProperties.class)
public class RateLimitConfig {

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
    UserRateLimitFilter standardRateLimit(ReactiveStringRedisTemplate redis,
                                          @Qualifier(SCRIPT_BEAN) RedisScript<List<Long>> script,
                                          RateLimitProperties limits, ProblemResponses problems,
                                          MeterRegistry meters) {
        return new UserRateLimitFilter(new UserRateLimiter(redis, script, STANDARD, limits.standard(),
                failOpenCounter(meters, STANDARD)), problems);
    }

    @Bean
    UserRateLimitFilter transferWriteRateLimit(ReactiveStringRedisTemplate redis,
                                               @Qualifier(SCRIPT_BEAN) RedisScript<List<Long>> script,
                                               RateLimitProperties limits, ProblemResponses problems,
                                               MeterRegistry meters) {
        return new UserRateLimitFilter(new UserRateLimiter(redis, script, TRANSFER_WRITE, limits.transferWrite(),
                failOpenCounter(meters, TRANSFER_WRITE)), problems);
    }

    private static Counter failOpenCounter(MeterRegistry meters, String limit) {
        return Counter.builder(FAIL_OPEN_METER)
                .description("Requests let through without a rate limit check because Redis did not answer")
                .tag("limit", limit)
                .register(meters);
    }
}
