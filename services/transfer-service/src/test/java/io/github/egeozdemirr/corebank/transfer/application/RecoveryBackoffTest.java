package io.github.egeozdemirr.corebank.transfer.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class RecoveryBackoffTest {

    private final RecoveryBackoff backoff = new RecoveryBackoff(Duration.ofMinutes(1), 2, Duration.ofHours(1));

    @Test
    void waitDoublesAfterEveryAttemptUpToTheMaximum() {
        assertThat(IntStream.rangeClosed(1, 9).mapToObj(backoff::delayAfter).map(Duration::toMinutes))
                .containsExactly(1L, 2L, 4L, 8L, 16L, 32L, 60L, 60L, 60L);
    }

    @Test
    void veryManyAttempts_stayAtTheMaximumWithoutOverflow() {
        assertThat(backoff.delayAfter(Integer.MAX_VALUE)).isEqualTo(Duration.ofHours(1));
    }

    @Test
    void attemptsBelowOne_areRefused() {
        assertThatThrownBy(() -> backoff.delayAfter(0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void inconsistentSettings_areRefused() {
        assertThatThrownBy(() -> new RecoveryBackoff(Duration.ZERO, 2, Duration.ofHours(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RecoveryBackoff(Duration.ofMinutes(1), 0, Duration.ofHours(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RecoveryBackoff(Duration.ofHours(2), 2, Duration.ofHours(1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void policy_isExhaustedAtItsMaximumAndRefusesNonsense() {
        PostingRecoveryPolicy policy = new PostingRecoveryPolicy(Duration.ofSeconds(30), 50, 10, backoff);

        assertThat(policy.isExhausted(9)).isFalse();
        assertThat(policy.isExhausted(10)).isTrue();
        assertThatThrownBy(() -> new PostingRecoveryPolicy(Duration.ofSeconds(30), 0, 10, backoff))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PostingRecoveryPolicy(Duration.ofSeconds(30), 50, 0, backoff))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PostingRecoveryPolicy(Duration.ofSeconds(-1), 50, 10, backoff))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
