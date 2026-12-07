package io.github.egeozdemirr.corebank.gateway.infrastructure.ratelimit;

import io.github.egeozdemirr.corebank.gateway.infrastructure.context.ProblemResponses;
import java.security.Principal;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Applies a {@link UserRateLimiter} to a route, keyed by the authenticated user (the token's subject). Routes run
 * after the security filter chain, so only requests with a valid token reach this filter; one without a subject is a
 * configuration error and is refused. A user over the limit gets 429 with {@code Retry-After} and the request never
 * reaches the service.
 */
public final class UserRateLimitFilter implements GatewayFilter {

    static final String RATE_LIMITED = "RATE_LIMITED";
    /** A bucket refills at least one request per second (RateLimitProperties.Limit): one second always suffices. */
    static final String RETRY_AFTER_SECONDS = "1";

    private final UserRateLimiter limiter;
    private final ProblemResponses problems;

    public UserRateLimitFilter(UserRateLimiter limiter, ProblemResponses problems) {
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
                .flatMap(allowed -> allowed ? chain.filter(exchange) : tooManyRequests(exchange));
    }

    private Mono<Void> tooManyRequests(ServerWebExchange exchange) {
        exchange.getResponse().getHeaders().set(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS);
        return problems.write(exchange, HttpStatus.TOO_MANY_REQUESTS, RATE_LIMITED,
                "Too many requests; try again after the time in Retry-After.");
    }
}
