package io.github.egeozdemirr.corebank.notification.infrastructure.messaging;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.springframework.util.backoff.BackOffExecution;

class KafkaConsumerConfigTest {

    private static final NotificationConsumerProperties PROPERTIES = new NotificationConsumerProperties(
            "banking.dlt.notification-service",
            Duration.ofSeconds(1), 2, Duration.ofSeconds(30));

    /** A failing event is retried with a growing wait, capped, and never given up on (ADR-0010). */
    @Test
    void backOff_growsToTheCapAndNeverStops() {
        BackOffExecution execution = KafkaConsumerConfig.unlimitedBackOff(PROPERTIES).start();

        long[] waits = LongStream.range(0, 10_000).map(attempt -> execution.nextBackOff()).toArray();

        assertThat(waits).startsWith(1_000, 2_000, 4_000, 8_000, 16_000, 30_000, 30_000);
        assertThat(waits).doesNotContain(BackOffExecution.STOP);
        assertThat(LongStream.of(waits).max()).hasValue(30_000);
    }
}
