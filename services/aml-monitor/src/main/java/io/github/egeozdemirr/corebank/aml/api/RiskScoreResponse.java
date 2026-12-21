package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.domain.risk.RiskScore;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** A customer's latest risk score with its breakdown, the largest contribution first; ids and numbers only. */
public record RiskScoreResponse(UUID customerId, int modelVersion, Instant calculatedAt, String score,
                                List<RiskContributionResponse> contributions) {

    public RiskScoreResponse {
        contributions = List.copyOf(contributions);
    }

    static RiskScoreResponse from(RiskScore score) {
        return new RiskScoreResponse(score.customer().value(), score.modelVersion(), score.calculatedAt(),
                score.score().toPlainString(),
                score.contributions().stream().map(RiskContributionResponse::from).toList());
    }
}
