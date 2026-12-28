package io.github.egeozdemirr.corebank.aml.infrastructure.messaging;

import org.apache.kafka.common.TopicPartition;

/**
 * How far a consumer group has come in one partition.
 *
 * @param processedUpTo the offset of the first event the group has not finished
 * @param end           the offset the next event will get; equal to processedUpTo when nothing waits
 */
public record PartitionProgress(TopicPartition partition, long processedUpTo, long end) {

    public boolean isBehind() {
        return processedUpTo < end;
    }

    public PartitionProgress withProcessedUpTo(long offset) {
        return new PartitionProgress(partition, offset, end);
    }
}
