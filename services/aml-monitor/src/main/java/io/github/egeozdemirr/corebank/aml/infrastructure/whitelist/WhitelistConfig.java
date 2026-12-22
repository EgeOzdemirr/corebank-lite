package io.github.egeozdemirr.corebank.aml.infrastructure.whitelist;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListedEntries;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistRules;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistScreening;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistValidity;
import io.github.egeozdemirr.corebank.aml.infrastructure.sanctions.SanctionsListsInForce;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The whitelist's rules, judged against the sanctions lists this instance screens with (ADR-0031). */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(WhitelistProperties.class)
class WhitelistConfig {

    @Bean
    WhitelistRules whitelistRules(WhitelistProperties properties) {
        return new WhitelistRules(new WhitelistValidity(properties.maximumValidityDays()),
                properties.noteRetention());
    }

    @Bean
    ListedEntries listedEntries(SanctionsListsInForce lists) {
        return new ListedEntries(lists.inOrder());
    }

    @Bean
    WhitelistScreening whitelistScreening(ListedEntries listedEntries) {
        return new WhitelistScreening(listedEntries);
    }
}
