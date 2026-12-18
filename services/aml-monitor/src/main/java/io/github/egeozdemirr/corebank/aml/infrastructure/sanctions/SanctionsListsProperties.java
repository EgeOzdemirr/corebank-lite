package io.github.egeozdemirr.corebank.aml.infrastructure.sanctions;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsSource;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code corebank.aml.sanctions}: where each list's file is, as a Spring resource location, and the titles and company
 * suffixes name normalisation leaves out (ADR-0031). Every source must have a location, so that no list is silently
 * left out of screening.
 */
@ConfigurationProperties("corebank.aml.sanctions")
public record SanctionsListsProperties(Map<SanctionsSource, String> lists, List<String> ignoredWords) {

    public SanctionsListsProperties {
        lists = Map.copyOf(Objects.requireNonNull(lists, "corebank.aml.sanctions.lists"));
        ignoredWords = List.copyOf(Objects.requireNonNull(ignoredWords, "corebank.aml.sanctions.ignored-words"));
        for (SanctionsSource source : SanctionsSource.values()) {
            if (!lists.containsKey(source) || lists.get(source).isBlank()) {
                throw new IllegalArgumentException("corebank.aml.sanctions.lists has no location for " + source);
            }
        }
    }
}
