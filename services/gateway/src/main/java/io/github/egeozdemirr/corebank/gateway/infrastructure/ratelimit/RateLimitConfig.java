package io.github.egeozdemirr.corebank.gateway.infrastructure.ratelimit;

import io.github.egeozdemirr.corebank.gateway.infrastructure.context.ProblemResponses;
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

    /** Spring Cloud Gateway's token bucket script; the bean is defined by its Redis auto-configuration. */
    private static final String SCRIPT_BEAN = "redisRequestRateLimiterScript";

    @Bean
    UserRateLimitFilter standardRateLimit(ReactiveStringRedisTemplate redis,
                                          @Qualifier(SCRIPT_BEAN) RedisScript<List<Long>> script,
                                          RateLimitProperties limits, ProblemResponses problems) {
        return new UserRateLimitFilter(new UserRateLimiter(redis, script, STANDARD, limits.standard()), problems);
    }

    @Bean
    UserRateLimitFilter transferWriteRateLimit(ReactiveStringRedisTemplate redis,
                                               @Qualifier(SCRIPT_BEAN) RedisScript<List<Long>> script,
                                               RateLimitProperties limits, ProblemResponses problems) {
        return new UserRateLimitFilter(new UserRateLimiter(redis, script, TRANSFER_WRITE, limits.transferWrite()),
                problems);
    }
}
