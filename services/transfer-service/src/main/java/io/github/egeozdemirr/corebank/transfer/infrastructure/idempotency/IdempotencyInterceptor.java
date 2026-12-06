package io.github.egeozdemirr.corebank.transfer.infrastructure.idempotency;

import io.github.egeozdemirr.corebank.transfer.application.IdempotencyKey;
import io.github.egeozdemirr.corebank.transfer.application.IdempotencyRejectedException;
import io.github.egeozdemirr.corebank.transfer.application.IdempotencyRejectedException.Reason;
import io.github.egeozdemirr.corebank.transfer.application.Requester;
import io.github.egeozdemirr.corebank.transfer.infrastructure.crypto.KeyedHash;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.util.ContentCachingResponseWrapper;
import org.springframework.web.util.WebUtils;

/**
 * Makes the write endpoints idempotent (ADR-0006). Before the controller: claim the key for this request, replay a
 * completed response, or refuse (missing or reused key, request still running, store unreachable). After it: store
 * the response, or release the key if the request failed with a 5xx before anything was committed. Rejections are
 * thrown, so the global exception handler turns them into problem details like every other error.
 */
class IdempotencyInterceptor implements HandlerInterceptor {

    static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
    static final String REPLAYED_HEADER = "Idempotent-Replayed";
    /** The Redis ACL lets transfer-service's user touch only keys with this prefix (infra/redis/start-redis.sh). */
    static final String KEY_PREFIX = "corebank:transfer-service:idempotency:";
    /** Domain separation from the request fingerprints hashed with the same key. */
    private static final String KEY_PURPOSE = "key" + RequestFingerprint.SEPARATOR;
    private static final String CLAIM_ATTRIBUTE = IdempotencyInterceptor.class.getName() + ".claim";
    private static final List<String> REPLAYED_HEADERS = List.of(HttpHeaders.LOCATION, HttpHeaders.CONTENT_TYPE);
    private static final int SERVER_ERROR = 500;

    private static final Logger LOG = LoggerFactory.getLogger(IdempotencyInterceptor.class);

    private final IdempotencyStore store;
    private final IdempotencyProperties properties;
    private final KeyedHash keyHash;
    private final RequestFingerprint fingerprint;
    private final IdempotentEndpoints endpoints;

    IdempotencyInterceptor(IdempotencyStore store, IdempotencyProperties properties, KeyedHash keyHash,
                           RequestFingerprint fingerprint, IdempotentEndpoints endpoints) {
        this.store = store;
        this.properties = properties;
        this.keyHash = keyHash;
        this.fingerprint = fingerprint;
        this.endpoints = endpoints;
    }

    /**
     * The store key of a user's idempotency key: an HMAC of both, so Redis holds neither the user id nor the key,
     * which the client chooses and which may hold anything its pattern allows, an IBAN or a TCKN included (KVKK).
     */
    static String storeKeyOf(KeyedHash keyHash, String actor, IdempotencyKey key) {
        return KEY_PREFIX + keyHash.hexOf(KEY_PURPOSE + actor + RequestFingerprint.SEPARATOR + key.value());
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        boolean proceed = true;
        if (endpoints.matches(request)) {
            IdempotencyKey key = idempotencyKeyOf(request);
            Optional<String> actor = authenticatedActor();
            if (actor.isPresent()) {
                proceed = claimOrReplay(request, response, actor.get(), key);
            }
        }
        return proceed;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler,
                                @Nullable Exception exception) {
        if (request.getAttribute(CLAIM_ATTRIBUTE) instanceof Claim claim) {
            try {
                finish(claim, request, response);
            } catch (DataAccessException unreachable) {
                // The response is already decided; the key stays in progress until its lease ends, and the
                // database's unique index still refuses a second transfer with this key (ADR-0006).
                LOG.error("Idempotency record not updated, store unreachable: resource={} status={} errorType={}",
                        resourceOf(request, response), response.getStatus(), unreachable.getClass().getSimpleName());
            }
        }
    }

    /**
     * Keys are scoped to the authenticated user (ADR-0012), so one user cannot replay or block another's request.
     * Security answers every unauthenticated request before this interceptor; without a user there is nothing to scope.
     */
    private static Optional<String> authenticatedActor() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof Requester requester) {
            return Optional.of(requester.user().value());
        }
        return Optional.empty();
    }

    /** Returns true if this request claimed the key and goes on to the controller. */
    private boolean claimOrReplay(HttpServletRequest request, HttpServletResponse response, String actor,
                                  IdempotencyKey key) throws IOException {
        Claim claim = new Claim(storeKeyOf(keyHash, actor, key), IdempotencyRecord.inProgress(
                fingerprint.of(request.getMethod(), request.getRequestURI(), bodyOf(request)),
                UUID.randomUUID().toString()));
        Optional<IdempotencyRecord> existing = claimOrRefuse(claim);
        if (existing.isPresent()) {
            replay(existing.get(), claim, response);
        } else {
            request.setAttribute(CLAIM_ATTRIBUTE, claim);
        }
        return existing.isEmpty();
    }

    /** A 5xx with nothing committed may be retried with the same key; anything else is the request's final answer. */
    private void finish(Claim claim, HttpServletRequest request, HttpServletResponse response) {
        String owner = claim.inProgress().ownerToken();
        if (response.getStatus() >= SERVER_ERROR && !CommitTracker.committedDuring(request)) {
            store.release(claim.storeKey(), owner);
        } else if (!store.complete(claim.storeKey(), claim.inProgress().completedWith(storedResponse(response)),
                properties.retention())) {
            LOG.warn("Idempotency response not stored, lease lost to a later request: resource={} status={}",
                    resourceOf(request, response), response.getStatus());
        }
    }

    /**
     * The transfer the request created or acted on. Log lines name it instead of the store key: the key is chosen by
     * the client and may hold anything its pattern allows, an IBAN or a TCKN included (KVKK).
     */
    private static String resourceOf(HttpServletRequest request, HttpServletResponse response) {
        return Optional.ofNullable(response.getHeader(HttpHeaders.LOCATION)).orElse(request.getRequestURI());
    }

    private static IdempotencyKey idempotencyKeyOf(HttpServletRequest request) {
        String header = request.getHeader(IDEMPOTENCY_KEY_HEADER);
        if (header == null || header.isBlank()) {
            throw new IdempotencyRejectedException(Reason.KEY_REQUIRED);
        }
        return new IdempotencyKey(header);
    }

    /** Fail closed: without the store a repeated request could not be recognised, so nothing is processed. */
    private Optional<IdempotencyRecord> claimOrRefuse(Claim claim) {
        try {
            return store.claim(claim.storeKey(), claim.inProgress(), properties.lease());
        } catch (DataAccessException unreachable) {
            throw new IdempotencyRejectedException(Reason.STORE_UNAVAILABLE, unreachable);
        }
    }

    private static void replay(IdempotencyRecord existing, Claim claim, HttpServletResponse response)
            throws IOException {
        if (!existing.fingerprint().equals(claim.inProgress().fingerprint())) {
            throw new IdempotencyRejectedException(Reason.KEY_REUSED);
        }
        if (existing.state() == IdempotencyRecord.State.IN_PROGRESS) {
            throw new IdempotencyRejectedException(Reason.REQUEST_IN_PROGRESS);
        }
        StoredResponse stored = existing.response();
        response.setStatus(stored.status());
        stored.headers().forEach(response::setHeader);
        response.setHeader(REPLAYED_HEADER, Boolean.TRUE.toString());
        response.getOutputStream().write(stored.body());
    }

    private static byte[] bodyOf(HttpServletRequest request) {
        CachedBodyRequest cached = WebUtils.getNativeRequest(request, CachedBodyRequest.class);
        if (cached == null) {
            throw new IllegalStateException("IdempotencyCachingFilter must wrap idempotent requests");
        }
        return cached.body();
    }

    private static StoredResponse storedResponse(HttpServletResponse response) {
        ContentCachingResponseWrapper buffered = WebUtils.getNativeResponse(response,
                ContentCachingResponseWrapper.class);
        if (buffered == null) {
            throw new IllegalStateException("IdempotencyCachingFilter must wrap idempotent responses");
        }
        Map<String, String> headers = REPLAYED_HEADERS.stream().filter(name -> response.getHeader(name) != null)
                .collect(Collectors.toUnmodifiableMap(Function.identity(), response::getHeader));
        return new StoredResponse(response.getStatus(), headers, buffered.getContentAsByteArray());
    }

    /** {@code storeKey}: the user's key, scoped by the acting user; {@code inProgress}: this request's record. */
    private record Claim(String storeKey, IdempotencyRecord inProgress) {
    }
}
