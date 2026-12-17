package io.github.egeozdemirr.corebank.generator.infrastructure.output;

import io.github.egeozdemirr.corebank.generator.application.TrafficOutput;
import io.github.egeozdemirr.corebank.generator.domain.GeneratedTraffic;
import io.github.egeozdemirr.corebank.generator.domain.SyntheticEvent;
import io.github.egeozdemirr.corebank.generator.infrastructure.contract.ContractEvents;
import io.github.egeozdemirr.corebank.generator.infrastructure.contract.ContractMessage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Writes a run to a directory: {@value #EVENTS_FILE_NAME}, one line per event in publication order with its topic,
 * key and value, and the labels beside it. A test or a notebook reads them without Kafka.
 */
public final class FileTrafficOutput implements TrafficOutput {

    public static final String EVENTS_FILE_NAME = "events.jsonl";

    private final Path directory;
    private final ContractEvents contractEvents;
    private final LabelLines labelLines;
    private final JsonMapper jsonMapper;

    public FileTrafficOutput(Path directory, ContractEvents contractEvents, LabelLines labelLines,
                             JsonMapper jsonMapper) {
        this.directory = directory;
        this.contractEvents = contractEvents;
        this.labelLines = labelLines;
        this.jsonMapper = jsonMapper;
    }

    @Override
    public void write(GeneratedTraffic traffic) {
        try {
            Files.createDirectories(directory);
            try (Writer writer = Files.newBufferedWriter(directory.resolve(EVENTS_FILE_NAME),
                    StandardCharsets.UTF_8)) {
                for (SyntheticEvent event : traffic.events()) {
                    writer.write(jsonMapper.writeValueAsString(line(contractEvents.toMessage(event))));
                    writer.write(System.lineSeparator());
                }
            }
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not write " + EVENTS_FILE_NAME, exception);
        }
        labelLines.write(directory, traffic.labels());
    }

    private ObjectNode line(ContractMessage message) {
        ObjectNode line = jsonMapper.createObjectNode();
        line.put("topic", message.topic());
        line.put("key", message.key());
        line.set("value", jsonMapper.readTree(message.json()));
        return line;
    }
}
