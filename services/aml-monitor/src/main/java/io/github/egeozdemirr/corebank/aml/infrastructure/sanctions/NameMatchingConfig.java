package io.github.egeozdemirr.corebank.aml.infrastructure.sanctions;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.NameMatcher;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.NameNormaliser;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Name normalisation with the configured ignored words, and token-based Jaro-Winkler matching (ADR-0031). */
@Configuration(proxyBeanMethods = false)
class NameMatchingConfig {

    @Bean
    NameNormaliser nameNormaliser(SanctionsListsProperties properties) {
        return new NameNormaliser(properties.ignoredWords());
    }

    @Bean
    NameMatcher nameMatcher(JaroWinklerTokenSimilarity tokenSimilarity) {
        return new NameMatcher(tokenSimilarity);
    }
}
