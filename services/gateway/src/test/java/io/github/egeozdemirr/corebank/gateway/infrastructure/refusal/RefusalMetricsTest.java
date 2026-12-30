package io.github.egeozdemirr.corebank.gateway.infrastructure.refusal;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.gateway.infrastructure.routing.PathTemplates;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

class RefusalMetricsTest {

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    /** Prometheus does not see an increase in a series' first sample, so the first refusal would be missing. */
    @Test
    void everyPathIsThereAtZeroFromTheStart_forBothRefusals() {
        assertThat(new RefusalMetrics(meters)).isNotNull();

        assertThat(PathTemplates.all()).isNotEmpty().allSatisfy(path -> {
            assertThat(refused(path, "401", RefusalMetrics.NO_VALID_TOKEN)).isZero();
            assertThat(refused(path, "403", RefusalMetrics.VALID_TOKEN)).isZero();
        });
    }

    private long refused(String path, String status, String token) {
        return Math.round(meters.get(RefusalMetrics.REFUSED_METER).tags(RefusalMetrics.PATH_TAG, path,
                RefusalMetrics.STATUS_TAG, status, RefusalMetrics.TOKEN_TAG, token).counter().count());
    }
}
