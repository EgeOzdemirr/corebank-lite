package io.github.egeozdemirr.corebank.gateway.infrastructure.ratelimit;

import io.github.egeozdemirr.corebank.gateway.infrastructure.context.ProblemResponses;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/** The answer to a request over any limit (ADR-0015): 429 with {@code Retry-After}, as a problem detail. */
final class TooManyRequests {

    static final String RATE_LIMITED = "RATE_LIMITED";
    /** A bucket refills at least one request per second (RateLimitProperties.Limit): one second always suffices. */
    static final String RETRY_AFTER_SECONDS = "1";

    private TooManyRequests() {
    }

    static Mono<Void> write(ServerWebExchange exchange, ProblemResponses problems) {
        exchange.getResponse().getHeaders().set(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS);
        return problems.write(exchange, HttpStatus.TOO_MANY_REQUESTS, RATE_LIMITED,
                "Too many requests; try again after the time in Retry-After.");
    }
}
