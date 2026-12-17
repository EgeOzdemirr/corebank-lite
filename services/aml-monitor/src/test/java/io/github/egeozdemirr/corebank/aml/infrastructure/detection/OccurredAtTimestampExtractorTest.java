package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.support.TestMessages;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.record.TimestampType;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** A record's time is when its event happened; it never becomes negative, which would make Kafka Streams drop it. */
class OccurredAtTimestampExtractorTest {

    private static final long KAFKA_TIME = 1_800_000_000_000L;
    private static final long PARTITION_TIME = 1_700_000_000_000L;
    private static final long NO_TIME = -1L;

    private final OccurredAtTimestampExtractor extractor = new OccurredAtTimestampExtractor(
            new EventEnvelopeReader(JsonMapper.builder().build()));

    @Test
    void eventTime_comesFromOccurredAt() {
        String message = TestMessages.transferPosted(UUID.randomUUID(), UUID.randomUUID(), TestMessages.OCCURRED_AT);

        assertThat(extractor.extract(record(message.getBytes(StandardCharsets.UTF_8), KAFKA_TIME), PARTITION_TIME))
                .isEqualTo(TestMessages.OCCURRED_AT.toEpochMilli());
    }

    @Test
    void unreadableEvent_keepsTheTimeKafkaGaveIt() {
        assertThat(extractor.extract(record(bytes("not json"), KAFKA_TIME), PARTITION_TIME)).isEqualTo(KAFKA_TIME);
    }

    @Test
    void unreadableEventWithoutATime_takesThePartitionsTime() {
        assertThat(extractor.extract(record(bytes("not json"), NO_TIME), PARTITION_TIME)).isEqualTo(PARTITION_TIME);
    }

    @Test
    void noTimeAnywhere_isNeverNegative() {
        assertThat(extractor.extract(record(null, NO_TIME), NO_TIME)).isZero();
    }

    private static ConsumerRecord<Object, Object> record(byte[] value, long timestamp) {
        return new ConsumerRecord<>(EventCatalog.TRANSFER_POSTED_V1.topic(), 0, 0L, timestamp,
                TimestampType.CREATE_TIME, 0, 0, null, value, new RecordHeaders(), Optional.empty());
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
