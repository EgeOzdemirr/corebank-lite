package io.github.egeozdemirr.corebank.transfer.infrastructure.idempotency;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

/**
 * Buffers the request body (for the fingerprint) and the response (to store it) of idempotent write requests. The
 * response reaches the client only after the interceptor stored it, so no client sees a response that a retry with
 * the same key would not get again.
 */
class IdempotencyCachingFilter extends OncePerRequestFilter {

    private final IdempotentEndpoints endpoints;

    IdempotencyCachingFilter(IdempotentEndpoints endpoints) {
        this.endpoints = endpoints;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !endpoints.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        ContentCachingResponseWrapper bufferedResponse = new ContentCachingResponseWrapper(response);
        try {
            chain.doFilter(new CachedBodyRequest(request), bufferedResponse);
        } finally {
            bufferedResponse.copyBodyToResponse();
        }
    }
}
