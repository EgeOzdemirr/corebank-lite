package io.github.egeozdemirr.corebank.audit.infrastructure.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.audit.domain.trail.InvalidAuditEventException;
import io.github.egeozdemirr.corebank.audit.domain.trail.InvalidAuditEventException.Violation;
import io.github.egeozdemirr.corebank.audit.support.TestEvents;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.kafka.listener.ListenerExecutionFailedException;

/** Failed and dead-lettered events are logged with identifiers and the error type only, never content (KVKK). */
@ExtendWith(OutputCaptureExtension.class)
class FailedMessageLoggingTest {

    private static final String TOPIC = EventCatalog.TRANSFER_POSTED_V1.topic();

    private final List<ConsumerRecord<?, ?>> published = new ArrayList<>();
    private final Counter deadLettered = KafkaConsumerConfig.deadLetteredCounter(new SimpleMeterRegistry());
    private final DeadLetterLoggingRecoverer recoverer = new DeadLetterLoggingRecoverer(
            (message, exception) -> published.add(message), deadLettered);

    @Test
    void deadLetteredEvent_isLoggedWithIdTopicAndErrorTypeOnly(CapturedOutput output) {
        UUID eventId = UUID.randomUUID();
        ConsumerRecord<String, String> message = message(eventId.toString());
        Exception failure = new ListenerExecutionFailedException("Listener failed",
                new InvalidAuditEventException(Violation.EVENT_TYPE_MISMATCH, "eventType"));

        recoverer.accept(message, failure);

        assertThat(published).containsExactly(message);
        assertThat(deadLettered.count()).isOne();
        assertThat(output.getOut()).contains("ERROR", "eventId=" + eventId, "topic=" + TOPIC,
                "errorType=InvalidAuditEventException/EVENT_TYPE_MISMATCH");
        assertThat(output.getOut()).doesNotContain(TestEvents.PERSONAL_DATA_MARKER);
    }

    @Test
    void failedPublication_isNeitherLoggedNorCountedAsDeadLettered(CapturedOutput output) {
        DeadLetterLoggingRecoverer failing = new DeadLetterLoggingRecoverer((message, exception) -> {
            throw new IllegalStateException("broker unavailable");
        }, deadLettered);

        assertThatThrownBy(() -> failing.accept(message(UUID.randomUUID().toString()), new RuntimeException()))
                .isInstanceOf(IllegalStateException.class);
        assertThat(output.getOut()).doesNotContain("dead-letter topic");
        assertThat(deadLettered.count()).isZero();
    }

    /** The header is producer input: anything but a UUID could be message content and is not logged. */
    @Test
    void eventIdHeaderThatIsNotAUuid_isLoggedAsUnknown() {
        assertThat(MessageLogFields.eventId(message(TestEvents.PERSONAL_DATA_MARKER)))
                .isEqualTo(MessageLogFields.UNKNOWN);
        assertThat(MessageLogFields.eventId(new ConsumerRecord<>(TOPIC, 0, 0, "key", "value")))
                .isEqualTo(MessageLogFields.UNKNOWN);
    }

    @Test
    void errorType_isTheInnermostCauseOfOtherFailures() {
        Exception failure = new ListenerExecutionFailedException("Listener failed",
                new IllegalStateException("wrapper", new ClassCastException("detail")));

        assertThat(MessageLogFields.errorType(failure)).isEqualTo("ClassCastException");
        assertThat(MessageLogFields.errorType(new IllegalArgumentException()))
                .isEqualTo("IllegalArgumentException");
        assertThat(MessageLogFields.errorType(null)).isEqualTo(MessageLogFields.UNKNOWN);
    }

    @Test
    void failedAttempt_isLoggedWithIdentifiersAndErrorTypeOnly(CapturedOutput output) {
        UUID eventId = UUID.randomUUID();
        FailedAttemptLogger logger = new FailedAttemptLogger();

        logger.failedDelivery(message(eventId.toString()), new ListenerExecutionFailedException("Listener failed",
                new IllegalStateException(TestEvents.PERSONAL_DATA_MARKER)), 3);
        logger.recoveryFailed(message(eventId.toString()), new RuntimeException(),
                new IllegalStateException(TestEvents.PERSONAL_DATA_MARKER));

        assertThat(output.getOut()).contains("WARN", "eventId=" + eventId, "topic=" + TOPIC, "partition=0",
                "offset=0", "attempt=3", "errorType=IllegalStateException");
        assertThat(output.getOut()).contains("ERROR", "could not be sent to the dead-letter topic");
        assertThat(output.getOut()).doesNotContain(TestEvents.PERSONAL_DATA_MARKER);
    }

    private static ConsumerRecord<String, String> message(String eventIdHeader) {
        ConsumerRecord<String, String> message = new ConsumerRecord<>(TOPIC, 0, 0, "account-1",
                TestEvents.message(UUID.randomUUID(), EventCatalog.TRANSFER_POSTED_V1));
        message.headers().add(MessageLogFields.EVENT_ID_HEADER,
                eventIdHeader.getBytes(StandardCharsets.UTF_8));
        return message;
    }
}
