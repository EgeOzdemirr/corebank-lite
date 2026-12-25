package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.control.ControlDefinition;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.retention.RetentionPolicy;
import java.time.Clock;
import org.springframework.stereotype.Service;

/** ITGC-DAT-01: what the monitoring keeps about people was deleted when due, and not before (ADR-0033, ADR-0034). */
@Service
class RetentionControl implements ItgcControl {

    private static final ControlId ID = new ControlId("ITGC-DAT-01");
    private static final int VERSION = 1;

    private final RetentionEvidence evidence;
    private final RetentionPolicy policy;
    private final Clock clock;

    RetentionControl(RetentionEvidence evidence, RetentionPolicy policy, Clock clock) {
        this.evidence = evidence;
        this.policy = policy;
        this.clock = clock;
    }

    /** The periods are in every run's record, so a changed one shows. */
    @Override
    public ControlDefinition definition() {
        return new ControlDefinition(ID, VERSION, "records %d days, parties of false positives %d days, grace %d days"
                .formatted(policy.record().toDays(), policy.falsePositiveParties().toDays(),
                        policy.grace().toDays()));
    }

    @Override
    public String title() {
        return "Records are deleted when due, and not before";
    }

    @Override
    public Examination examine() {
        return evidence.review().examine(policy, clock.instant(), evidence.untested());
    }
}
