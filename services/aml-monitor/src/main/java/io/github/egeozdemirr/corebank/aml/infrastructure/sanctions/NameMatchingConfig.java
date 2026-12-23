package io.github.egeozdemirr.corebank.aml.infrastructure.sanctions;

import io.github.egeozdemirr.corebank.aml.domain.rule.RuleSet;
import io.github.egeozdemirr.corebank.aml.domain.rule.SanctionsScreeningParameters;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.HolderRescreening;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListedEntries;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.NameMatcher;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.NameNormaliser;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.PartyScreening;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsScreening;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ScreeningBasis;
import io.github.egeozdemirr.corebank.aml.domain.staff.PartyNameCheck;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Name normalisation with the configured ignored words, token-based Jaro-Winkler matching, and R05's screening with
 * them (ADR-0031).
 */
@Configuration(proxyBeanMethods = false)
class NameMatchingConfig {

    @Bean
    NameNormaliser nameNormaliser(SanctionsListsProperties properties) {
        return new NameNormaliser(properties.ignoredWords());
    }

    /** Notes are compared with the parties' names as screening reads names (ADR-0034). */
    @Bean
    PartyNameCheck partyNameCheck(NameNormaliser nameNormaliser) {
        return new PartyNameCheck(nameNormaliser);
    }

    @Bean
    NameMatcher nameMatcher(JaroWinklerTokenSimilarity tokenSimilarity) {
        return new NameMatcher(tokenSimilarity);
    }

    /** R05: the version in force, screening against the lists in force (ADR-0031). */
    @Bean
    PartyScreening partyScreening(RuleSet rulesInForce, SanctionsListsInForce lists, NameNormaliser nameNormaliser,
                                  NameMatcher nameMatcher) {
        return new PartyScreening(rulesInForce.definitionOf(SanctionsScreeningParameters.RULE),
                new SanctionsScreening(nameNormaliser, nameMatcher, lists.inOrder()));
    }

    /** Account holders again, with the same rule version and lists (ADR-0031, K7). */
    @Bean
    HolderRescreening holderRescreening(PartyScreening partyScreening, ListedEntries listedEntries,
                                        RuleSet rulesInForce, SanctionsListsInForce lists) {
        return new HolderRescreening(partyScreening, listedEntries, ScreeningBasis.of(
                rulesInForce.definitionOf(SanctionsScreeningParameters.RULE), lists.inOrder()));
    }
}
