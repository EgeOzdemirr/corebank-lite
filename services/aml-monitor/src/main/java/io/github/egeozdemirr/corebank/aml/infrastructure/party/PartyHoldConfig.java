package io.github.egeozdemirr.corebank.aml.infrastructure.party;

import io.github.egeozdemirr.corebank.aml.domain.detection.Detector;
import io.github.egeozdemirr.corebank.aml.domain.detection.TransactionRules;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyHold;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleSet;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The parties' hold, checked against the rules in force when the context starts (ADR-0030): a hold that does not
 * outlast the longest rule window, the late-arrival allowance and the job's interval would silently lose the parties
 * of some alerts, for example after a rule's window is made longer, so the service refuses to start.
 */
@Configuration
@EnableConfigurationProperties(PartyHoldProperties.class)
class PartyHoldConfig {

    @Bean
    PartyHold partyHold(PartyHoldProperties properties, RuleSet rulesInForce) {
        PartyHold hold = new PartyHold(properties.hold(), properties.lateArrivalAllowance());
        hold.requireLongerThan(new Detector(TransactionRules.inForce(rulesInForce)).memory(), properties.interval());
        return hold;
    }
}
