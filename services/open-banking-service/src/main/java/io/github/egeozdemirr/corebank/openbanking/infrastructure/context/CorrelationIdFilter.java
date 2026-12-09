package io.github.egeozdemirr.corebank.openbanking.infrastructure.context;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Keeps the caller's {@code X-Correlation-Id} (set by the gateway, ADR-0019) in the logging context for the request,
 * so its events carry it, and echoes it back. A missing or unsafe value is replaced by a new id, so nobody can put
 * arbitrary text into logs and events.
 */
@Component
class CorrelationIdFilter extends OncePerRequestFilter {

    static final String HEADER = "X-Correlation-Id";

    private static final Pattern SAFE_VALUE = Pattern.compile("^[A-Za-z0-9._:-]{1,64}$");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String correlationId = correlationIdOf(request);
        response.setHeader(HEADER, correlationId);
        try (MDC.MDCCloseable ignored = MDC.putCloseable(MdcRequestContext.CORRELATION_ID_KEY, correlationId)) {
            chain.doFilter(request, response);
        }
    }

    private static String correlationIdOf(HttpServletRequest request) {
        String received = request.getHeader(HEADER);
        if (received == null || !SAFE_VALUE.matcher(received).matches()) {
            return UUID.randomUUID().toString();
        }
        return received;
    }
}
