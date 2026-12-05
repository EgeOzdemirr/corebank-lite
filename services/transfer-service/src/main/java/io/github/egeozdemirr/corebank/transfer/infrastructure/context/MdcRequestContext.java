package io.github.egeozdemirr.corebank.transfer.infrastructure.context;

import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

/** Reads the values {@link LoggingContextFilter} and {@link MdcActorContext} put into the logging context. */
@Component
class MdcRequestContext implements RequestContext {

    static final String CORRELATION_ID_KEY = "correlationId";
    static final String ACTOR_USER_ID_KEY = "actorUserId";

    /**
     * Work that neither starts from an authenticated request nor runs as a named {@code SystemActor} (a job that
     * forgot to name itself) is attributed to the system without a name, under the reserved prefix (ADR-0008); a
     * token can never claim that prefix (ADR-0012).
     */
    static final String SYSTEM_ACTOR = UserId.SYSTEM_PREFIX + "unattributed";

    @Override
    public String correlationId() {
        return Optional.ofNullable(MDC.get(CORRELATION_ID_KEY)).orElseGet(() -> UUID.randomUUID().toString());
    }

    @Override
    public String actorUserId() {
        return Optional.ofNullable(MDC.get(ACTOR_USER_ID_KEY)).orElse(SYSTEM_ACTOR);
    }
}
