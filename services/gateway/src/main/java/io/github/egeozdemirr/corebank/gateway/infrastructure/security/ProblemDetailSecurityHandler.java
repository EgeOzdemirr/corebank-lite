package io.github.egeozdemirr.corebank.gateway.infrastructure.security;

import io.github.egeozdemirr.corebank.gateway.infrastructure.context.ProblemResponses;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.security.web.server.authorization.ServerAccessDeniedHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Answers a missing or invalid token (401) and a path the gateway does not route (403) with the same problem details
 * and stable {@code errorCode} the services use, plus the standard {@code WWW-Authenticate} header (RFC 6750). The
 * detail never repeats what the token contained. Such requests never reach the rate limiter or a service.
 */
@Component
public class ProblemDetailSecurityHandler implements ServerAuthenticationEntryPoint, ServerAccessDeniedHandler {

    static final String UNAUTHENTICATED = "UNAUTHENTICATED";
    static final String FORBIDDEN = "FORBIDDEN";
    private static final String BEARER = "Bearer";
    private static final String INVALID_TOKEN = "Bearer error=\"invalid_token\"";
    private static final String INSUFFICIENT_SCOPE = "Bearer error=\"insufficient_scope\"";

    private final ProblemResponses problems;

    public ProblemDetailSecurityHandler(ProblemResponses problems) {
        this.problems = problems;
    }

    @Override
    public Mono<Void> commence(ServerWebExchange exchange, AuthenticationException exception) {
        String challenge = exception instanceof OAuth2AuthenticationException ? INVALID_TOKEN : BEARER;
        exchange.getResponse().getHeaders().set(HttpHeaders.WWW_AUTHENTICATE, challenge);
        return problems.write(exchange, HttpStatus.UNAUTHORIZED, UNAUTHENTICATED, "A valid access token is required.");
    }

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, AccessDeniedException exception) {
        exchange.getResponse().getHeaders().set(HttpHeaders.WWW_AUTHENTICATE, INSUFFICIENT_SCOPE);
        return problems.write(exchange, HttpStatus.FORBIDDEN, FORBIDDEN, "The gateway does not route this request.");
    }
}
