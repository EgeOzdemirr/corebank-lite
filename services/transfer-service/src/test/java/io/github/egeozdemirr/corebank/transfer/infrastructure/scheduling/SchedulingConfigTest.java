package io.github.egeozdemirr.corebank.transfer.infrastructure.scheduling;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.transfer.infrastructure.grpc.AccountServiceProperties;
import java.math.BigDecimal;
import java.time.Duration;
import org.junit.jupiter.api.Test;

/** The recovery settings must keep recovery and request apart, and a run inside its lock (ADR-0005). */
class SchedulingConfigTest {

    private static final AccountServiceProperties ACCOUNT_SERVICE = new AccountServiceProperties(
            Duration.ofSeconds(2), Duration.ofSeconds(5),
            new AccountServiceProperties.Retry(3, Duration.ofMillis(100), BigDecimal.TWO, Duration.ofSeconds(1)));

    private final SchedulingConfig config = new SchedulingConfig();

    @Test
    void defaultSettings_areAccepted() {
        assertThat(config.postingRecoveryPolicy(recovery(Duration.ofSeconds(30), 50, Duration.ofMinutes(10)),
                ACCOUNT_SERVICE).maxAttempts()).isEqualTo(10);
    }

    @Test
    void graceNotLongerThanThePostingBudget_stopsTheStartup() {
        assertThatThrownBy(() -> config.postingRecoveryPolicy(
                recovery(Duration.ofSeconds(5), 50, Duration.ofMinutes(10)), ACCOUNT_SERVICE))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("grace");
    }

    @Test
    void lockShorterThanAFullBatch_stopsTheStartup() {
        assertThatThrownBy(() -> config.postingRecoveryPolicy(
                recovery(Duration.ofSeconds(30), 60, Duration.ofMinutes(5)), ACCOUNT_SERVICE))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("lock-at-most-for");
    }

    /** A run posts a batch of transfers and then a batch of reversals (ADR-0016): one batch's worth is too short. */
    @Test
    void lockCoveringOnlyOneRound_stopsTheStartup() {
        assertThatThrownBy(() -> config.postingRecoveryPolicy(
                recovery(Duration.ofSeconds(30), 50, Duration.ofMinutes(5)), ACCOUNT_SERVICE))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("lock-at-most-for");
    }

    private static PostingRecoveryProperties recovery(Duration grace, int batchSize, Duration lockAtMostFor) {
        return new PostingRecoveryProperties(grace, batchSize, 10, Duration.ofMinutes(1), 2, Duration.ofHours(1),
                lockAtMostFor);
    }
}
