package io.github.egeozdemirr.corebank.gateway.infrastructure.context;

import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Prepares every request before anything else runs, so even a refused one carries a correlation id:
 * <ul>
 *   <li>{@code X-Correlation-Id}: kept if it is safe to put into logs and events, otherwise replaced by a new one; sent
 *       to the service and returned to the caller.</li>
 *   <li>{@code X-Actor-User-Id}: removed. The acting user is the token's subject (ADR-0012); the services ignore the
 *       header anyway, and it should not travel further.</li>
 * </ul>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestHeadersFilter implements WebFilter {

    public static final String CORRELATION_ID_HEADER = "X-Correlation-Id";
    public static final String ACTOR_HEADER = "X-Actor-User-Id";

    /** The format the services accept for a correlation id. */
    private static final Pattern SAFE_CORRELATION_ID = Pattern.compile("^[A-Za-z0-9._:-]{1,64}$");

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String correlationId = correlationIdOf(exchange.getRequest());
        ServerHttpRequest request = exchange.getRequest().mutate()
                .headers(headers -> {
                    headers.remove(ACTOR_HEADER);
                    headers.set(CORRELATION_ID_HEADER, correlationId);
                })
                .build();
        exchange.getResponse().getHeaders().set(CORRELATION_ID_HEADER, correlationId);
        return chain.filter(exchange.mutate().request(request).build());
    }

    private static String correlationIdOf(ServerHttpRequest request) {
        String header = request.getHeaders().getFirst(CORRELATION_ID_HEADER);
        if (header == null || !SAFE_CORRELATION_ID.matcher(header).matches()) {
            return UUID.randomUUID().toString();
        }
        return header;
    }
}
