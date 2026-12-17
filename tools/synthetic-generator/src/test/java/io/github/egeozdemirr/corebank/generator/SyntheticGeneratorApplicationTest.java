package io.github.egeozdemirr.corebank.generator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.generator.infrastructure.output.FileTrafficOutput;
import io.github.egeozdemirr.corebank.generator.infrastructure.output.LabelLines;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

/** The packaged settings bind, the run writes its files, and a wrong setting stops the run before it starts. */
class SyntheticGeneratorApplicationTest {

    @TempDir
    private Path directory;

    @Test
    void theDefaultSettings_writeARunToFiles() throws IOException {
        try (ConfigurableApplicationContext context = application()
                .run("--corebank.generator.output-directory=" + directory)) {
            assertThat(context.isActive()).isTrue();
        }

        assertThat(Files.size(directory.resolve(FileTrafficOutput.EVENTS_FILE_NAME))).isPositive();
        assertThat(Files.readAllLines(directory.resolve(LabelLines.FILE_NAME))).isNotEmpty();
    }

    @Test
    void aWrongSetting_stopsTheRun() {
        assertThatThrownBy(() -> application().run("--corebank.generator.output-directory=" + directory,
                "--corebank.generator.traffic.bank.bank-code=9999").close())
                .hasRootCauseInstanceOf(IllegalArgumentException.class);
        assertThat(directory.resolve(FileTrafficOutput.EVENTS_FILE_NAME)).doesNotExist();
    }

    private static SpringApplicationBuilder application() {
        return new SpringApplicationBuilder(SyntheticGeneratorApplication.class);
    }
}
