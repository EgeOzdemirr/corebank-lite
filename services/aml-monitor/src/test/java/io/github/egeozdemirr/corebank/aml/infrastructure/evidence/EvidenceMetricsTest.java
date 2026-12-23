package io.github.egeozdemirr.corebank.aml.infrastructure.evidence;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** The counter behind the alarm CorebankAmlEvidencePackFailed (ADR-0034). */
@ExtendWith(OutputCaptureExtension.class)
class EvidenceMetricsTest {

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final EvidenceMetrics metrics = new EvidenceMetrics(meters);

    @Test
    void aFailure_isCountedFromZero_andNamesItsCase(CapturedOutput output) {
        assertThat(failures()).as("there before the first failure").isZero();
        CaseId id = new CaseId(UUID.randomUUID());

        metrics.notKept(id);

        assertThat(failures()).isEqualTo(1);
        assertThat(output).contains("ERROR", "Case " + id + " stays open");
    }

    private long failures() {
        return Math.round(meters.get(EvidenceMetrics.FAILURES).counter().count());
    }
}
