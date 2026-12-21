package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.domain.risk.RiskContribution;
import java.time.Instant;
import java.util.UUID;

/**
 * One line of a risk score's breakdown: the alert, its rule version and weight, and how much of the weight its age
 * leaves. Decimals are strings, so their places survive any JSON reader.
 */
public record RiskContributionResponse(UUID alertId, String ruleId, int ruleVersion, String weight,
                                       Instant detectedAt, String decay, String contribution) {

    static RiskContributionResponse from(RiskContribution contribution) {
        return new RiskContributionResponse(contribution.alert().alertId().value(),
                contribution.alert().rule().ruleId().value(), contribution.alert().rule().version().number(),
                contribution.alert().weight().value().toPlainString(), contribution.alert().detectedAt(),
                contribution.decay().toPlainString(), contribution.contribution().toPlainString());
    }
}
