package io.github.egeozdemirr.corebank.openbanking.infrastructure.monitoring;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.openbanking.application.InformationRead;
import io.github.egeozdemirr.corebank.openbanking.application.InformationResource;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

/** The metric of account information reads (ADR-0026): no id in its tags. */
class InformationReadCounterTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final InformationReadCounter counter = new InformationReadCounter(registry);

    @Test
    void reads_areCountedByResourceAndOutcomeOnly() {
        counter.count(InformationResource.TRANSACTIONS, InformationRead.SERVED);
        counter.count(InformationResource.TRANSACTIONS, InformationRead.SERVED);

        assertThat(registry.get(InformationReadCounter.READS).tag("resource", "TRANSACTIONS")
                .tag("outcome", InformationRead.SERVED).counter().count()).isEqualTo(2);
        assertThat(registry.get(InformationReadCounter.READS).meter().getId().getTags()).extracting(Tag::getKey)
                .containsExactlyInAnyOrder("resource", "outcome");
    }
}
