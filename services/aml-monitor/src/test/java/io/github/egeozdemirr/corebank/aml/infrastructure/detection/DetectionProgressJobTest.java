package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.GroupProgress;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.PartitionProgress;
import io.github.egeozdemirr.corebank.jobs.ScheduledJobMetrics;
import io.github.egeozdemirr.corebank.jobs.ScheduledJobMonitoringProperties;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;

class DetectionProgressJobTest {

    private static final String GROUP = "corebank.aml-monitor.detection";
    private static final TopicPartition FIRST = new TopicPartition("banking.transfers.posted.v1", 0);
    private static final TopicPartition SECOND = new TopicPartition("banking.transfers.posted.v1", 1);

    private final MeterRegistry meters = new SimpleMeterRegistry();
    private final GroupProgress groupProgress = mock(GroupProgress.class);
    private final DetectionProgressJob job = new DetectionProgressJob(groupProgress, GROUP,
            new ScheduledJobMetrics(meters, Clock.systemUTC(), new ScheduledJobMonitoringProperties(
                    Map.of(DetectionProgressJob.JOB, Duration.ofMinutes(10)))), meters);

    @Test
    void everyPartitionShowsItsLatestMeasurement() {
        given(groupProgress.read(GROUP, MonitoredTopics.names())).willReturn(
                List.of(new PartitionProgress(FIRST, 3, 5), new PartitionProgress(SECOND, 7, 7)),
                List.of(new PartitionProgress(FIRST, 5, 6), new PartitionProgress(SECOND, 7, 7)));

        job.run();
        assertThat(value(DetectionProgressJob.PROCESSED_OFFSET, FIRST)).isEqualTo(3);
        assertThat(value(DetectionProgressJob.END_OFFSET, FIRST)).isEqualTo(5);

        job.run();
        assertThat(value(DetectionProgressJob.PROCESSED_OFFSET, FIRST)).isEqualTo(5);
        assertThat(value(DetectionProgressJob.END_OFFSET, FIRST)).isEqualTo(6);
        assertThat(value(DetectionProgressJob.END_OFFSET, SECOND)).isEqualTo(7);
    }

    /** Old numbers would say that detection keeps up; the job's own alarms report the failure. */
    @Test
    void aMeasurementThatFails_leavesNoOldNumbers() {
        given(groupProgress.read(GROUP, MonitoredTopics.names()))
                .willReturn(List.of(new PartitionProgress(FIRST, 5, 5)))
                .willThrow(new IllegalStateException("Kafka does not answer"));
        job.run();

        assertThatThrownBy(job::run).isInstanceOf(IllegalStateException.class);

        assertThat(meters.find(DetectionProgressJob.PROCESSED_OFFSET).gauges()).isEmpty();
        assertThat(meters.find(DetectionProgressJob.END_OFFSET).gauges()).isEmpty();
    }

    private long value(String meter, TopicPartition partition) {
        return Math.round(meters.get(meter).tags("topic", partition.topic(), "partition",
                String.valueOf(partition.partition())).gauge().value());
    }
}
