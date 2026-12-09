package io.github.egeozdemirr.corebank.gateway.infrastructure.ratelimit;

import io.github.egeozdemirr.corebank.gateway.infrastructure.context.ProblemResponses;
import java.util.Objects;
import org.springframework.core.Ordered;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * The limit per client address (ADR-0015), checked before the token: a flood of requests without a valid token never
 * reaches a user's bucket, so only this limit sees it, and the token check itself is spared. Runs after
 * RequestHeadersFilter, so a refused request still carries its correlation id, and before Spring Security's filter
 * chain. The management endpoints are not counted: Prometheus and the container platform call them all the time.
 *
 * <p>The address goes into the Redis key only, which expires with its bucket (seconds); never into a log line, a metric
 * or a span.
 */
public final class ClientAddressRateLimitFilter implements WebFilter, Ordered {

    /** Right after RequestHeadersFilter (highest precedence); Spring Security's chain runs at -100. */
    static final int ORDER = HIGHEST_PRECEDENCE + 1;
    /** A connection without a peer address (never seen with Netty) shares one bucket rather than passing unchecked. */
    static final String UNKNOWN_CLIENT = "unknown";

    private final TokenBucketLimiter limiter;
    private final ClientAddressResolver resolver;
    private final ServerWebExchangeMatcher uncounted;
    private final ProblemResponses problems;

    /**
     * @param uncounted the requests the limit does not apply to: the management endpoints
     */
    public ClientAddressRateLimitFilter(TokenBucketLimiter limiter, ClientAddressResolver resolver,
                                        ServerWebExchangeMatcher uncounted, ProblemResponses problems) {
        this.limiter = Objects.requireNonNull(limiter, "limiter");
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.uncounted = Objects.requireNonNull(uncounted, "uncounted");
        this.problems = Objects.requireNonNull(problems, "problems");
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        return uncounted.matches(exchange)
                .flatMap(match -> match.isMatch() ? chain.filter(exchange) : limit(exchange, chain));
    }

    @Override
    public int getOrder() {
        return ORDER;
    }

    private Mono<Void> limit(ServerWebExchange exchange, WebFilterChain chain) {
        String client = resolver.clientAddressOf(exchange.getRequest()).orElse(UNKNOWN_CLIENT);
        return limiter.tryAcquire(client)
                .flatMap(allowed -> allowed ? chain.filter(exchange) : TooManyRequests.write(exchange, problems));
    }
}
