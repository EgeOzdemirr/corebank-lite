package io.github.egeozdemirr.corebank.gateway.infrastructure.ratelimit;

import io.github.egeozdemirr.corebank.gateway.infrastructure.context.ProblemResponses;
import java.security.Principal;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Applies a {@link TokenBucketLimiter} to a route, keyed by the authenticated user (the token's subject). Routes run
 * after the security filter chain, so only requests with a valid token reach this filter; one without a subject is a
 * configuration error and is refused. A user over the limit gets 429 with {@code Retry-After} and the request never
 * reaches the service.
 */
public final class UserRateLimitFilter implements GatewayFilter {

    private final TokenBucketLimiter limiter;
    private final ProblemResponses problems;

    public UserRateLimitFilter(TokenBucketLimiter limiter, ProblemResponses problems) {
        this.limiter = limiter;
        this.problems = problems;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        return exchange.getPrincipal()
                .map(Principal::getName)
                .switchIfEmpty(Mono.error(() -> new IllegalStateException(
                        "A routed request reached the rate limiter without an authenticated user")))
                .flatMap(limiter::tryAcquire)
                .flatMap(allowed -> allowed ? chain.filter(exchange) : TooManyRequests.write(exchange, problems));
    }
}
