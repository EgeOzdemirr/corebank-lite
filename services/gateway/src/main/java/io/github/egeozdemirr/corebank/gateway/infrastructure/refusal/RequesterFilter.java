package io.github.egeozdemirr.corebank.gateway.infrastructure.refusal;

import java.security.Principal;
import java.util.Optional;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Notes the valid token's user on the exchange. It runs inside Spring Security's chain, right after the token check,
 * because {@link RefusedRequestFilter} stands outside the chain to see every answer and cannot ask there who was
 * logged in.
 */
public final class RequesterFilter implements WebFilter {

    private static final String REQUESTER = RequesterFilter.class.getName() + ".requester";

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        return exchange.getPrincipal()
                .map(Principal::getName)
                .doOnNext(user -> exchange.getAttributes().put(REQUESTER, user))
                .then(chain.filter(exchange));
    }

    static Optional<String> requesterOf(ServerWebExchange exchange) {
        return Optional.ofNullable(exchange.getAttribute(REQUESTER));
    }
}
