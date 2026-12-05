package io.github.egeozdemirr.corebank.account.infrastructure.context;

import java.util.Optional;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

/** Reads the values {@link LoggingContextFilter} put into the logging context. */
@Component
class MdcRequestContext implements RequestContext {

    static final String CORRELATION_ID_KEY = "correlationId";
    static final String ACTOR_USER_ID_KEY = "actorUserId";

    @Override
    public String correlationId() {
        return Optional.ofNullable(MDC.get(CORRELATION_ID_KEY)).orElseGet(() -> UUID.randomUUID().toString());
    }

    /**
     * There is no fallback actor (ADR-0012): every change account-service records comes from an authenticated
     * request, so work without one is a bug and must not be attributed to anyone.
     */
    @Override
    public String actorUserId() {
        String actor = MDC.get(ACTOR_USER_ID_KEY);
        if (actor == null) {
            throw new IllegalStateException("No authenticated user in this context");
        }
        return actor;
    }
}
