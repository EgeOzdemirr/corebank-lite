package io.github.egeozdemirr.corebank.openbanking.infrastructure.context;

import java.util.Optional;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

/**
 * Reads the request's correlation id from the logging context, where {@link CorrelationIdFilter} puts it. Work outside
 * a request, such as the expiry job, gets a new one per event.
 */
@Component
class MdcRequestContext implements RequestContext {

    static final String CORRELATION_ID_KEY = "correlationId";

    @Override
    public String correlationId() {
        return Optional.ofNullable(MDC.get(CORRELATION_ID_KEY)).orElseGet(() -> UUID.randomUUID().toString());
    }
}
