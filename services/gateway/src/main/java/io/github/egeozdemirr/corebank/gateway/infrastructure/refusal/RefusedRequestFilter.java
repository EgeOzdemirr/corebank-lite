package io.github.egeozdemirr.corebank.gateway.infrastructure.refusal;

import io.github.egeozdemirr.corebank.gateway.infrastructure.context.RequestHeadersFilter;
import io.github.egeozdemirr.corebank.gateway.infrastructure.routing.PathTemplates;
import java.time.Clock;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.core.Ordered;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * The one place that sees every request answered 401 or 403 (ADR-0036): by the token check, by the gateway's own rule
 * against paths it does not route, and by a service whose role the user lacks. The answer does not wait for the record.
 */
final class RefusedRequestFilter implements WebFilter, Ordered {

    /**
     * After RequestHeadersFilter, which sets the correlation id, and the limit per client address, whose 429 is no
     * refused access; before Spring Security's chain (-100).
     */
    static final int ORDER = HIGHEST_PRECEDENCE + 2;
    static final String OTHER_METHOD = "OTHER";

    private static final Set<HttpStatusCode> REFUSALS = Set.of(HttpStatus.UNAUTHORIZED, HttpStatus.FORBIDDEN);
    private static final List<HttpMethod> KNOWN_METHODS = List.of(HttpMethod.values());

    private final RefusalRecorder recorder;
    private final Clock clock;

    RefusedRequestFilter(RefusalRecorder recorder, Clock clock) {
        this.recorder = recorder;
        this.clock = clock;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        return chain.filter(exchange).doFinally(signal -> recordIfRefused(exchange));
    }

    @Override
    public int getOrder() {
        return ORDER;
    }

    private void recordIfRefused(ServerWebExchange exchange) {
        HttpStatusCode status = exchange.getResponse().getStatusCode();
        if (status != null && REFUSALS.contains(status)) {
            recorder.record(refusedRequest(exchange, status));
        }
    }

    private RefusedRequest refusedRequest(ServerWebExchange exchange, HttpStatusCode status) {
        ServerHttpRequest request = exchange.getRequest();
        return new RefusedRequest(
                RequesterFilter.requesterOf(exchange).orElse(null),
                nameOf(request.getMethod()),
                PathTemplates.templateOf(request.getPath().pathWithinApplication()),
                status.value(),
                correlationIdOf(request),
                clock.instant());
    }

    /** RequestHeadersFilter has set one; a record without it would still be worth more than none. */
    private static String correlationIdOf(ServerHttpRequest request) {
        String correlationId = request.getHeaders().getFirst(RequestHeadersFilter.CORRELATION_ID_HEADER);
        return correlationId == null ? UUID.randomUUID().toString() : correlationId;
    }

    /** HTTP lets a caller write any word as the method; only the ones it defines are kept. */
    private static String nameOf(HttpMethod method) {
        return KNOWN_METHODS.contains(method) ? method.name() : OTHER_METHOD;
    }
}
