package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerId;
import io.github.egeozdemirr.corebank.aml.domain.risk.RiskScore;
import io.github.egeozdemirr.corebank.aml.domain.risk.RiskScoreNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Answers an AML analyst's or supervisor's question for a customer's risk score and its breakdown. */
@Service
public class ReadRiskScoreService {

    private final RiskScoreReader scores;

    public ReadRiskScoreService(RiskScoreReader scores) {
        this.scores = scores;
    }

    /** The score and its breakdown in one read, so the job cannot replace one between the two. */
    @Transactional(readOnly = true)
    public RiskScore scoreOf(CustomerId customer) {
        return scores.find(customer).orElseThrow(() -> new RiskScoreNotFoundException(customer));
    }
}
