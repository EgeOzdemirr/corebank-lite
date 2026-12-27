package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.application.ReadRiskScoreService;
import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerId;
import io.github.egeozdemirr.corebank.aml.domain.viewing.Viewer;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * A customer's risk score and its breakdown for AML staff (ADR-0028, K20). The answer holds ids, rule versions and
 * numbers, never a name or an IBAN; each read is recorded with its reason (ADR-0038).
 */
@RestController
@RequestMapping("/api/v1/aml/customers")
public class RiskScoreController {

    private static final Logger LOG = LoggerFactory.getLogger(RiskScoreController.class);

    private final ReadRiskScoreService riskScores;

    public RiskScoreController(ReadRiskScoreService riskScores) {
        this.riskScores = riskScores;
    }

    @GetMapping("/{customerId}/risk-score")
    public RiskScoreResponse riskScore(@PathVariable UUID customerId, Viewer viewer) {
        RiskScoreResponse score = RiskScoreResponse.from(riskScores.scoreOf(new CustomerId(customerId), viewer));
        LOG.info("Risk score read: customer {} by {}", customerId, viewer.staff());
        return score;
    }
}
