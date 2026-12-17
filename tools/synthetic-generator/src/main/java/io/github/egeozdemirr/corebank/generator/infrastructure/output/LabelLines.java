package io.github.egeozdemirr.corebank.generator.infrastructure.output;

import io.github.egeozdemirr.corebank.generator.domain.EventId;
import io.github.egeozdemirr.corebank.generator.domain.Label;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes the labels as JSON lines, apart from the events (ADR-0028). A label names accounts and events by their ids
 * only, never a name or an IBAN.
 */
public final class LabelLines {

    public static final String FILE_NAME = "labels.jsonl";

    private final JsonMapper jsonMapper;

    public LabelLines(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    public void write(Path directory, List<Label> labels) {
        try (Writer writer = Files.newBufferedWriter(directory.resolve(FILE_NAME), StandardCharsets.UTF_8)) {
            for (Label label : labels) {
                writer.write(jsonMapper.writeValueAsString(line(label)));
                writer.write(System.lineSeparator());
            }
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not write " + FILE_NAME, exception);
        }
    }

    private static LabelLine line(Label label) {
        return new LabelLine(label.labelId().toString(), label.pattern().name(), label.pattern().ruleId(),
                label.expectation().name(), label.subject().toString(),
                label.eventIds().stream().map(EventId::toString).toList(), label.from().toString(),
                label.until().toString());
    }

    /** One line of the file; its fields are written in this order, so a run's file repeats byte for byte. */
    private record LabelLine(String labelId, String pattern, String ruleId, String expectation,
                             String subjectAccountId, List<String> eventIds, String from, String until) {
    }
}
