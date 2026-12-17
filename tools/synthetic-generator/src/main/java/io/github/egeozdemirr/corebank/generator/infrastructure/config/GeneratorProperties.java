package io.github.egeozdemirr.corebank.generator.infrastructure.config;

import io.github.egeozdemirr.corebank.generator.domain.GenerationSettings;
import java.nio.file.Path;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of a run ({@code corebank.generator}). Every value is synthetic and lives in configuration, none in code
 * (ADR-0028).
 *
 * @param output where the events go
 * @param outputDirectory where the files go: the events with {@code FILE}, the labels always
 * @param traffic what to generate
 */
@ConfigurationProperties("corebank.generator")
public record GeneratorProperties(OutputKind output, Path outputDirectory, GenerationSettings traffic) {

    public GeneratorProperties {
        Objects.requireNonNull(output, "corebank.generator.output must be FILE or KAFKA");
        Objects.requireNonNull(outputDirectory, "corebank.generator.output-directory must be set");
        Objects.requireNonNull(traffic, "corebank.generator.traffic must be set");
    }
}
