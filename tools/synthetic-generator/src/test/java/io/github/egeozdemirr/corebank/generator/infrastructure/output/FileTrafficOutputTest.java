package io.github.egeozdemirr.corebank.generator.infrastructure.output;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.generator.application.SyntheticTrafficService;
import io.github.egeozdemirr.corebank.generator.domain.GeneratedTraffic;
import io.github.egeozdemirr.corebank.generator.domain.SyntheticEvent.AccountOpening;
import io.github.egeozdemirr.corebank.generator.infrastructure.contract.ContractEvents;
import io.github.egeozdemirr.corebank.generator.infrastructure.names.DatafakerHolderNames;
import io.github.egeozdemirr.corebank.generator.support.TestSettings;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class FileTrafficOutputTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @TempDir
    private Path first;
    @TempDir
    private Path second;

    @Test
    void aRun_writesOneLinePerEventInPublicationOrder_andTheLabelsBesideThem() throws IOException {
        GeneratedTraffic traffic = run(first);

        List<String> events = Files.readAllLines(first.resolve(FileTrafficOutput.EVENTS_FILE_NAME));
        List<String> labels = Files.readAllLines(first.resolve(LabelLines.FILE_NAME));
        assertThat(events).hasSize(traffic.events().size());
        assertThat(labels).hasSize(traffic.labels().size());
        JsonNode line = JSON.readTree(events.getFirst());
        assertThat(line.get("topic").stringValue()).startsWith("banking.");
        assertThat(line.get("key").stringValue()).isEqualTo(traffic.events().getFirst().partitionKey().toString());
        assertThat(line.get("value").get("eventId").stringValue())
                .isEqualTo(traffic.events().getFirst().eventId().toString());
        JsonNode label = JSON.readTree(labels.getFirst());
        assertThat(label.get("ruleId").stringValue()).isEqualTo(traffic.labels().getFirst().pattern().ruleId());
        assertThat(label.get("eventIds").size()).isEqualTo(traffic.labels().getFirst().eventIds().size());
    }

    @Test
    void theSameSeed_writesTheSameFiles_byteForByte() throws IOException {
        run(first);
        run(second);

        for (String file : List.of(FileTrafficOutput.EVENTS_FILE_NAME, LabelLines.FILE_NAME)) {
            assertThat(Files.readAllBytes(second.resolve(file))).as(file)
                    .isEqualTo(Files.readAllBytes(first.resolve(file)));
        }
    }

    @Test
    void labels_carryNoNameOrIban() throws IOException {
        GeneratedTraffic traffic = run(first);

        String labels = Files.readString(first.resolve(LabelLines.FILE_NAME), StandardCharsets.UTF_8);
        traffic.events().stream().filter(AccountOpening.class::isInstance).map(AccountOpening.class::cast)
                .forEach(opening -> assertThat(labels).doesNotContain(opening.account().holderName())
                        .doesNotContain(opening.account().iban().value()));
    }

    private static GeneratedTraffic run(Path directory) {
        FileTrafficOutput output = new FileTrafficOutput(directory, new ContractEvents(JSON), new LabelLines(JSON),
                JSON);
        return new SyntheticTrafficService(new DatafakerHolderNames(), output).run(TestSettings.small());
    }
}
