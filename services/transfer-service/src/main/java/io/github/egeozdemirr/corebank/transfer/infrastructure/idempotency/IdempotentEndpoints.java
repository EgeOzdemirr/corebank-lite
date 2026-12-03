package io.github.egeozdemirr.corebank.transfer.infrastructure.idempotency;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.http.HttpMethod;
import org.springframework.util.AntPathMatcher;

/** The write endpoints that require an Idempotency-Key: create, approve and reject a transfer. */
final class IdempotentEndpoints {

    static final List<String> PATTERNS = List.of("/api/v1/transfers", "/api/v1/transfers/*/approval",
            "/api/v1/transfers/*/rejection");

    private final AntPathMatcher matcher = new AntPathMatcher();

    boolean matches(HttpServletRequest request) {
        return HttpMethod.POST.matches(request.getMethod())
                && PATTERNS.stream().anyMatch(pattern -> matcher.match(pattern, request.getRequestURI()));
    }
}
