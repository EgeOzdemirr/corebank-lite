package io.github.egeozdemirr.corebank.aml.infrastructure.alertstore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.DeadLetters;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.InvalidEventException;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.InvalidEventException.Violation;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;

class DeadLettersTest {

    private static final String TOPIC = "banking.aml.alerts.v1";

    @Test
    void logsTheEventIdOnlyWhenTheHeaderIsAUuid() {
        UUID eventId = UUID.randomUUID();

        assertThat(DeadLetters.eventId(message(eventId.toString()).headers())).isEqualTo(eventId.toString());
        assertThat(DeadLetters.eventId(message("TR990999990000000000001111").headers())).isEqualTo(DeadLetters.UNKNOWN);
        assertThat(DeadLetters.eventId(new ConsumerRecord<>(TOPIC, 0, 0, "key", "value").headers()))
                .isEqualTo(DeadLetters.UNKNOWN);
    }

    @Test
    void theErrorTypeIsTheInnermostCausesClassWithoutItsMessage() {
        Exception wrapped = new IllegalStateException("outer", new IllegalArgumentException("quotes the message"));

        assertThat(DeadLetters.errorType(wrapped)).isEqualTo("IllegalArgumentException");
        assertThat(DeadLetters.errorType(null)).isEqualTo(DeadLetters.UNKNOWN);
    }

    /** The parser's error is kept only as a redacted cause, which names nothing; the violation names the problem. */
    @Test
    void anInvalidEventNamesItsViolation() {
        Exception wrapped = new IllegalStateException("listener failed", new InvalidEventException(
                Violation.INVALID_FIELD, "sourceIban", new IllegalArgumentException("not a Turkish IBAN")));

        assertThat(DeadLetters.errorType(wrapped)).isEqualTo("InvalidEventException/INVALID_FIELD");
    }

    @Test
    void aDeadLetterIsPublishedThenCounted() {
        ConsumerRecordRecoverer publisher = mock(ConsumerRecordRecoverer.class);
        Counter deadLettered = DeadLetters.counter(new SimpleMeterRegistry());
        ConsumerRecord<String, String> message = message(UUID.randomUUID().toString());
        IllegalStateException failure = new IllegalStateException("invalid");

        new DeadLetterLoggingRecoverer(publisher, deadLettered).accept(message, failure);

        verify(publisher).accept(message, failure);
        assertThat(deadLettered.count()).isOne();
    }

    private static ConsumerRecord<String, String> message(String eventIdHeader) {
        ConsumerRecord<String, String> message = new ConsumerRecord<>(TOPIC, 0, 0, "key", "value");
        message.headers().add(DeadLetters.EVENT_ID_HEADER, eventIdHeader.getBytes(StandardCharsets.UTF_8));
        return message;
    }
}
