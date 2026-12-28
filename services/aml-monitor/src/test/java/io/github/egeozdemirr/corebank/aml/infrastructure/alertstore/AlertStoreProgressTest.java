package io.github.egeozdemirr.corebank.aml.infrastructure.alertstore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.GroupProgress;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.PartitionProgress;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.MockConsumer;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.ConsumerFactory;

class AlertStoreProgressTest {

    private static final String GROUP = "corebank.aml-monitor.alert-store";
    private static final TopicPartition FINISHED = new TopicPartition(AlertListener.TOPIC, 0);
    private static final TopicPartition WAITING = new TopicPartition(AlertListener.TOPIC, 1);

    private final GroupProgress groupProgress = mock(GroupProgress.class);
    @SuppressWarnings("unchecked")
    private final ConsumerFactory<Object, Object> consumers = mock(ConsumerFactory.class);
    private final MockConsumer<Object, Object> kafka = new MockConsumer<>("earliest");
    private final AlertStoreProgress progress = new AlertStoreProgress(groupProgress, consumers, GROUP);

    @Test
    void nothingIsRead_whenTheStoreHasCommittedEverything() {
        given(groupProgress.read(GROUP, List.of(AlertListener.TOPIC)))
                .willReturn(List.of(new PartitionProgress(FINISHED, 7, 7)));

        assertThat(progress.read()).containsExactly(new PartitionProgress(FINISHED, 7, 7));
        verifyNoInteractions(consumers);
    }

    /** Offset 5 holds a marker, 6 the first alert that is not stored, 7 its marker. */
    @Test
    void whatWaitsStartsAtTheFirstAlert_notAtTheMarkerInFrontOfIt() {
        given(groupProgress.read(GROUP, List.of(AlertListener.TOPIC)))
                .willReturn(List.of(new PartitionProgress(FINISHED, 7, 7), new PartitionProgress(WAITING, 5, 8)));
        given(consumers.createConsumer(eq(GROUP), eq(GROUP), any(), any())).willReturn(kafka);
        kafka.schedulePollTask(() -> {
            kafka.updateBeginningOffsets(Map.of(WAITING, 0L));
            kafka.addRecord(new ConsumerRecord<>(WAITING.topic(), WAITING.partition(), 6, "account", "alert"));
        });

        Map<TopicPartition, PartitionProgress> read = progress.read().stream()
                .collect(Collectors.toMap(PartitionProgress::partition, Function.identity()));

        assertThat(read).containsEntry(FINISHED, new PartitionProgress(FINISHED, 7, 7))
                .containsEntry(WAITING, new PartitionProgress(WAITING, 6, 8));
        assertThat(kafka.closed()).isTrue();
    }
}
