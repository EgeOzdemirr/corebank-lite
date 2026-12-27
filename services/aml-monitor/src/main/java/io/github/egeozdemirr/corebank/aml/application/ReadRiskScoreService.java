package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerId;
import io.github.egeozdemirr.corebank.aml.domain.risk.RiskScore;
import io.github.egeozdemirr.corebank.aml.domain.risk.RiskScoreNotFoundException;
import io.github.egeozdemirr.corebank.aml.domain.viewing.ViewReason;
import io.github.egeozdemirr.corebank.aml.domain.viewing.Viewer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Answers an AML analyst's or supervisor's question for a customer's risk score and its breakdown. */
@Service
public class ReadRiskScoreService {

    private final RiskScoreReader scores;
    private final RecordViewService views;

    public ReadRiskScoreService(RiskScoreReader scores, RecordViewService views) {
        this.scores = scores;
        this.views = views;
    }

    /** The score and its breakdown in one read, so the job cannot replace one between the two. */
    @Transactional
    public RiskScore scoreOf(CustomerId customer, Viewer viewer) {
        ViewReason reason = viewer.statedReason();
        RiskScore score = scores.find(customer).orElseThrow(() -> new RiskScoreNotFoundException(customer));
        views.shown(viewer, reason, ViewedItems.of(score));
        return score;
    }
}
