package io.github.egeozdemirr.corebank.itgc.infrastructure.evidence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.itgc.application.RecordEvidenceService;
import io.github.egeozdemirr.corebank.itgc.support.TestEvents;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;
import tools.jackson.databind.json.JsonMapper;

/** An event nobody can test is on record before it leaves the topic, and no log line holds any of its content. */
@ExtendWith(OutputCaptureExtension.class)
class UnreadableEventsTest {

    private static final String EVENT_ID_HEADER = "eventId";

    private final RecordEvidenceService evidence = mock(RecordEvidenceService.class);
    private final ConsumerRecordRecoverer deadLetters = mock(ConsumerRecordRecoverer.class);
    private final Counter deadLettered = new SimpleMeterRegistry().counter("dead.lettered");
    private final UnreadableEvents unreadable = new UnreadableEvents(
            new EvidenceReaders(List.of(new PostedTransferReader(evidence)), JsonMapper.builder().build()), evidence,
            deadLetters, deadLettered);
    private final ConsumerRecord<String, String> message = TestEvents.message(EventCatalog.TRANSFER_POSTED_V1,
            TestEvents.BENEFICIARY);
    private final Exception failure = new IllegalStateException(TestEvents.BENEFICIARY,
            new InvalidEventException("makerUserId", new IllegalArgumentException(TestEvents.BENEFICIARY)));

    @Test
    void theFindingIsStored_beforeTheEventLeavesTheTopic() {
        unreadable.accept(message, failure);

        var order = inOrder(evidence, deadLetters);
        order.verify(evidence).recordUnreadable(any());
        order.verify(deadLetters).accept(message, failure);
        assertThat(deadLettered.count()).isEqualTo(1);
    }

    @Test
    void anEventThatCannotBePutOnRecord_staysInTheTopic() {
        doThrow(new IllegalStateException("database")).when(evidence).recordUnreadable(any());

        assertThatThrownBy(() -> unreadable.accept(message, failure)).isInstanceOf(IllegalStateException.class);
        verify(deadLetters, never()).accept(any(), any(Exception.class));
        assertThat(deadLettered.count()).isZero();
    }

    /** The error handler tries again, so it must not look as if the event had been dealt with. */
    @Test
    void anEventTheDeadLetterTopicRefuses_isNotCounted() {
        doThrow(new KafkaException("no answer")).when(deadLetters).accept(any(), any(Exception.class));

        assertThatThrownBy(() -> unreadable.accept(message, failure)).isInstanceOf(KafkaException.class);
        assertThat(deadLettered.count()).isZero();
    }

    @Test
    void theLog_namesTheEventAndTheField_andQuotesNothing(CapturedOutput output) {
        UUID eventId = UUID.randomUUID();
        message.headers().add(EVENT_ID_HEADER, eventId.toString().getBytes(StandardCharsets.UTF_8));

        unreadable.failedDelivery(message, failure, 3);
        unreadable.accept(message, failure);

        assertThat(output).contains(eventId.toString(), "InvalidEventException/makerUserId", "attempt=3")
                .doesNotContain(TestEvents.BENEFICIARY);
    }

    @Test
    void anIdThatIsNone_isNotLogged() {
        assertThat(UnreadableEvents.eventId(message)).isEqualTo("unknown");

        message.headers().add(EVENT_ID_HEADER, TestEvents.BENEFICIARY.getBytes(StandardCharsets.UTF_8));
        assertThat(UnreadableEvents.eventId(message)).isEqualTo("unknown");
    }

    @Test
    void anotherError_isNamedByItsInnermostCause() {
        assertThat(UnreadableEvents.errorType(new IllegalStateException(new KafkaException("quoted"))))
                .isEqualTo("KafkaException");
    }
}
