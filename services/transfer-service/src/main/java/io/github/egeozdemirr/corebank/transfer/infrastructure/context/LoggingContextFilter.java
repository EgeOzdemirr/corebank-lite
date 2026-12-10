package io.github.egeozdemirr.corebank.transfer.infrastructure.context;

import io.github.egeozdemirr.corebank.transfer.application.Requester;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import org.slf4j.MDC;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Puts the correlation id and the acting user into the logging context for the duration of a request and echoes
 * the correlation id back to the caller.
 *
 * <p>The actor is the subject of the validated access token (ADR-0012); this filter runs after Spring Security's,
 * so the token has been checked by then. An {@code X-Actor-User-Id} header is ignored. The correlation id header is
 * validated by {@link CorrelationIds}.
 */
@Component
class LoggingContextFilter extends OncePerRequestFilter {

    static final String CORRELATION_ID_HEADER = "X-Correlation-Id";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String correlationId = CorrelationIds.fromCaller(request.getHeader(CORRELATION_ID_HEADER));
        MDC.put(MdcRequestContext.CORRELATION_ID_KEY, correlationId);
        authenticatedActor().ifPresent(actor -> MDC.put(MdcRequestContext.ACTOR_USER_ID_KEY, actor));
        response.setHeader(CORRELATION_ID_HEADER, correlationId);
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove(MdcRequestContext.CORRELATION_ID_KEY);
            MDC.remove(MdcRequestContext.ACTOR_USER_ID_KEY);
        }
    }

    private static Optional<String> authenticatedActor() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof Requester requester) {
            return Optional.of(requester.user().value());
        }
        return Optional.empty();
    }
}
