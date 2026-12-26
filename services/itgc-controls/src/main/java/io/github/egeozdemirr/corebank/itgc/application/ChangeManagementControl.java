package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.acceptance.RiskAcceptances;
import io.github.egeozdemirr.corebank.itgc.domain.change.Change;
import io.github.egeozdemirr.corebank.itgc.domain.change.ChangeCompensations;
import io.github.egeozdemirr.corebank.itgc.domain.change.ChangePolicy;
import io.github.egeozdemirr.corebank.itgc.domain.control.AcceptedFinding;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlDefinition;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.control.TokenHealth;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * ITGC-CM-01: every change on the protected branch came through a pull request that somebody else approved and whose
 * required checks were green (ADR-0033). What the owner accepted is reported as accepted, never left out. The report
 * also shows the branch's rules and how long the control's own token still lets it look.
 */
@Service
class ChangeManagementControl implements ItgcControl {

    private static final Logger LOG = LoggerFactory.getLogger(ChangeManagementControl.class);
    private static final ControlId ID = new ControlId("ITGC-CM-01");
    private static final int VERSION = 3;

    private final ChangePolicy policy;
    private final ChangeCompensations compensations;
    private final RiskAcceptances acceptances;
    private final ChangeHistory history;
    private final SourceToken token;
    private final TokenWarning tokenWarning;
    private final Clock clock;

    ChangeManagementControl(ChangeCompensations compensations, RiskAcceptances acceptances, ChangeHistory history,
                            SourceToken token, TokenWarning tokenWarning, Clock clock) {
        this.policy = compensations.policy();
        this.compensations = compensations;
        this.acceptances = acceptances;
        this.history = history;
        this.token = token;
        this.tokenWarning = tokenWarning;
        this.clock = clock;
    }

    @Override
    public ControlDefinition definition() {
        return new ControlDefinition(ID, VERSION, "change-policy v" + policy.version() + " risk-acceptances v"
                + acceptances.version());
    }

    @Override
    public String title() {
        return "Every change on main was approved and tested";
    }

    @Override
    public Examination examine() {
        List<Change> changes = history.changes();
        Examination examination = withAcceptances(policy.examine(changes, history.protection()), changes);
        TokenHealth health = token.health();
        Instant now = clock.instant();
        health.warning(now, tokenWarning.before()).ifPresent(warning -> LOG.warn(
                "The token of a control's source needs attention: control={}, source={}, warning={}, expiresAt={}", ID,
                health.source().id(), warning, health.expiresAt().orElse(null)));
        return examination.withEvidence(health.asEvidence(now, tokenWarning.before()));
    }

    private Examination withAcceptances(Examination examination, List<Change> changes) {
        LocalDate today = LocalDate.now(clock);
        List<AcceptedFinding> accepted = acceptances.covering(ID, examination.findings(),
                compensations.holdingFor(changes), today);
        return examination.accepting(accepted)
                .withEvidence(acceptances.asEvidence(ID, today));
    }
}
