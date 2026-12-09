package io.github.egeozdemirr.corebank.openbanking.infrastructure.context;

import java.util.Optional;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

/**
 * Reads the request's correlation id and actor from the logging context, where the request filter of the consent API
 * (the next roadmap step) puts them, as in account- and transfer-service.
 */
@Component
class MdcRequestContext implements RequestContext {

    static final String CORRELATION_ID_KEY = "correlationId";
    static final String ACTOR_USER_ID_KEY = "actorUserId";

    @Override
    public String correlationId() {
        return Optional.ofNullable(MDC.get(CORRELATION_ID_KEY)).orElseGet(() -> UUID.randomUUID().toString());
    }

    /** No fallback actor (ADR-0012): a consent changed without an authenticated user is a bug. */
    @Override
    public String actorUserId() {
        String actor = MDC.get(ACTOR_USER_ID_KEY);
        if (actor == null) {
            throw new IllegalStateException("No authenticated user in this context");
        }
        return actor;
    }
}
