package io.github.egeozdemirr.corebank.generator.infrastructure.output;

import io.github.egeozdemirr.corebank.generator.application.TrafficOutput;
import io.github.egeozdemirr.corebank.generator.domain.GeneratedTraffic;
import io.github.egeozdemirr.corebank.generator.domain.SyntheticEvent;
import io.github.egeozdemirr.corebank.generator.infrastructure.contract.ContractEvents;
import io.github.egeozdemirr.corebank.generator.infrastructure.contract.ContractMessage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

/**
 * Publishes a run's events as P1's relay does: the partition key as the message key, the headers {@code eventId},
 * {@code eventType} and {@code schemaVersion}, one account's events in order (an idempotent producer). The labels go to
 * a file beside it, never to Kafka. The record time is the time of sending, not the event's: the topics keep messages
 * for days by that time, and consumers read the event's time from {@code occurredAt}.
 */
public final class KafkaTrafficOutput implements TrafficOutput {

    private static final String EVENT_ID = "eventId";
    private static final String EVENT_TYPE = "eventType";
    private static final String SCHEMA_VERSION = "schemaVersion";

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ContractEvents contractEvents;
    private final LabelLines labelLines;
    private final Path labelDirectory;

    public KafkaTrafficOutput(KafkaTemplate<String, String> kafkaTemplate, ContractEvents contractEvents,
                              LabelLines labelLines, Path labelDirectory) {
        this.kafkaTemplate = kafkaTemplate;
        this.contractEvents = contractEvents;
        this.labelLines = labelLines;
        this.labelDirectory = labelDirectory;
    }

    @Override
    public void write(GeneratedTraffic traffic) {
        List<CompletableFuture<SendResult<String, String>>> sends = new ArrayList<>(traffic.events().size());
        for (SyntheticEvent event : traffic.events()) {
            sends.add(kafkaTemplate.send(record(contractEvents.toMessage(event))));
        }
        kafkaTemplate.flush();
        try {
            CompletableFuture.allOf(sends.toArray(CompletableFuture[]::new)).join();
        } catch (CompletionException exception) {
            throw new IllegalStateException("Kafka did not accept every event; publish the run again", exception);
        }
        try {
            Files.createDirectories(labelDirectory);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not create " + labelDirectory, exception);
        }
        labelLines.write(labelDirectory, traffic.labels());
    }

    private static ProducerRecord<String, String> record(ContractMessage message) {
        RecordHeaders headers = new RecordHeaders();
        headers.add(EVENT_ID, utf8(message.eventId()));
        headers.add(EVENT_TYPE, utf8(message.definition().eventType()));
        headers.add(SCHEMA_VERSION, utf8(Integer.toString(message.definition().schemaVersion())));
        return new ProducerRecord<>(message.topic(), null, null, message.key(), message.json(), headers);
    }

    private static byte[] utf8(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
