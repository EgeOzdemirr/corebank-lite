package io.github.egeozdemirr.corebank.openbanking.infrastructure.monitoring;

import io.github.egeozdemirr.corebank.openbanking.application.InformationResource;
import io.github.egeozdemirr.corebank.openbanking.application.port.InformationReadMetrics;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/** The counter {@value #READS}, with the resource and the outcome as its only tags (ADR-0026). */
@Component
class InformationReadCounter implements InformationReadMetrics {

    static final String READS = "corebank.openbanking.reads";

    private final MeterRegistry registry;

    InformationReadCounter(MeterRegistry registry) {
        this.registry = registry;
    }

    @Override
    public void count(InformationResource resource, String outcome) {
        Counter.builder(READS)
                .description("Account information reads of third parties, by resource and outcome")
                .tag("resource", resource.name())
                .tag("outcome", outcome)
                .register(registry)
                .increment();
    }
}
