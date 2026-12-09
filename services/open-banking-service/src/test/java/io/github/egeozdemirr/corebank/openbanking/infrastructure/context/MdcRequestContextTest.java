package io.github.egeozdemirr.corebank.openbanking.infrastructure.context;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

class MdcRequestContextTest {

    private final MdcRequestContext context = new MdcRequestContext();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void readsTheCorrelationIdPlacedByTheFilter() {
        MDC.put(MdcRequestContext.CORRELATION_ID_KEY, "trace-1");

        assertThat(context.correlationId()).isEqualTo("trace-1");
    }

    @Test
    void outsideARequest_eachEventGetsANewCorrelationId() {
        assertThat(context.correlationId()).isNotBlank().isNotEqualTo(context.correlationId());
    }
}
