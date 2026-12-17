package io.github.egeozdemirr.corebank.aml.infrastructure.alertstore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;

class MessageLogFieldsTest {

    private static final String TOPIC = "banking.aml.alerts.v1";

    @Test
    void logsTheEventIdOnlyWhenTheHeaderIsAUuid() {
        UUID eventId = UUID.randomUUID();

        assertThat(MessageLogFields.eventId(message(eventId.toString()))).isEqualTo(eventId.toString());
        assertThat(MessageLogFields.eventId(message("TR990999990000000000001111"))).isEqualTo(MessageLogFields.UNKNOWN);
        assertThat(MessageLogFields.eventId(new ConsumerRecord<>(TOPIC, 0, 0, "key", "value")))
                .isEqualTo(MessageLogFields.UNKNOWN);
    }

    @Test
    void theErrorTypeIsTheInnermostCausesClassWithoutItsMessage() {
        Exception wrapped = new IllegalStateException("outer", new IllegalArgumentException("quotes the message"));

        assertThat(MessageLogFields.errorType(wrapped)).isEqualTo("IllegalArgumentException");
        assertThat(MessageLogFields.errorType(null)).isEqualTo(MessageLogFields.UNKNOWN);
    }

    @Test
    void aDeadLetterIsPublishedThenCounted() {
        ConsumerRecordRecoverer publisher = mock(ConsumerRecordRecoverer.class);
        Counter deadLettered = AlertStoreConsumerConfig.deadLetteredCounter(new SimpleMeterRegistry());
        ConsumerRecord<String, String> message = message(UUID.randomUUID().toString());
        IllegalStateException failure = new IllegalStateException("invalid");

        new DeadLetterLoggingRecoverer(publisher, deadLettered).accept(message, failure);

        verify(publisher).accept(message, failure);
        assertThat(deadLettered.count()).isOne();
    }

    private static ConsumerRecord<String, String> message(String eventIdHeader) {
        ConsumerRecord<String, String> message = new ConsumerRecord<>(TOPIC, 0, 0, "key", "value");
        message.headers().add(MessageLogFields.EVENT_ID_HEADER, eventIdHeader.getBytes(StandardCharsets.UTF_8));
        return message;
    }
}
