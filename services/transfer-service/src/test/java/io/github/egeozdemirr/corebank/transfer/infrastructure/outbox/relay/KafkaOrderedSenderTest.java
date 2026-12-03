package io.github.egeozdemirr.corebank.transfer.infrastructure.outbox.relay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.errors.TimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;

class KafkaOrderedSenderTest {

    private static final String FIRST_KEY = "00000000-0000-4000-8000-00000000000a";
    private static final String SECOND_KEY = "00000000-0000-4000-8000-00000000000b";

    private final List<UUID> sentIds = new ArrayList<>();
    private final Set<UUID> failing = new HashSet<>();
    private KafkaOrderedSender sender;
    private long nextSequence;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenAnswer(invocation -> {
            ProducerRecord<String, String> message = invocation.getArgument(0);
            UUID eventId = UUID.fromString(new String(
                    message.headers().lastHeader(KafkaOrderedSender.EVENT_ID_HEADER).value(), StandardCharsets.UTF_8));
            sentIds.add(eventId);
            if (failing.contains(eventId)) {
                return CompletableFuture.failedFuture(new TimeoutException("broker unreachable"));
            }
            return CompletableFuture.completedFuture(null);
        });
        sender = new KafkaOrderedSender(kafkaTemplate, properties(Duration.ofSeconds(1)));
    }

    @Test
    void failedEvent_stopsItsKeyForTheRoundButNotTheOtherKeys() {
        PendingOutboxEvent firstOfA = event(FIRST_KEY);
        PendingOutboxEvent secondOfA = event(FIRST_KEY);
        PendingOutboxEvent thirdOfA = event(FIRST_KEY);
        PendingOutboxEvent firstOfB = event(SECOND_KEY);
        PendingOutboxEvent secondOfB = event(SECOND_KEY);
        failing.add(secondOfA.id());

        Set<UUID> acknowledged = sender.send(List.of(firstOfA, firstOfB, secondOfA, secondOfB, thirdOfA));

        assertThat(acknowledged).containsExactlyInAnyOrder(firstOfA.id(), firstOfB.id(), secondOfB.id());
        assertThat(sentIds).doesNotContain(thirdOfA.id());
    }

    @Test
    void nextEventOfAKey_isSentOnlyAfterThePreviousOneOfThatKey() {
        PendingOutboxEvent firstOfA = event(FIRST_KEY);
        PendingOutboxEvent secondOfA = event(FIRST_KEY);
        PendingOutboxEvent firstOfB = event(SECOND_KEY);

        sender.send(List.of(firstOfA, secondOfA, firstOfB));

        // Wave one carries the first event of each key; the second event of A waits for wave two.
        assertThat(sentIds).containsExactly(firstOfA.id(), firstOfB.id(), secondOfA.id());
    }

    @Test
    void sendTimeout_mustBePositive() {
        assertThatThrownBy(() -> properties(Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("send-timeout");
    }

    private PendingOutboxEvent event(String partitionKey) {
        nextSequence++;
        return new PendingOutboxEvent(UUID.randomUUID(), nextSequence, OutboxRows.TOPIC, partitionKey,
                "TransferRequested", 1, "{}");
    }

    private static OutboxRelayProperties properties(Duration sendTimeout) {
        return new OutboxRelayProperties(true, 10, sendTimeout, Duration.ofDays(7), 100);
    }
}
