package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.change.ChangePolicy;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlDefinition;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.control.TokenHealth;
import java.time.Clock;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * ITGC-CM-01: every change on the protected branch came through a pull request that somebody else approved and whose
 * required checks were green (ADR-0033). The report also shows the branch's rules and how long the control's own token
 * still lets it look.
 */
@Service
class ChangeManagementControl implements ItgcControl {

    private static final Logger LOG = LoggerFactory.getLogger(ChangeManagementControl.class);
    private static final ControlId ID = new ControlId("ITGC-CM-01");
    private static final int VERSION = 1;

    private final ChangePolicy policy;
    private final ChangeHistory history;
    private final SourceToken token;
    private final TokenWarning tokenWarning;
    private final Clock clock;

    ChangeManagementControl(ChangePolicy policy, ChangeHistory history, SourceToken token, TokenWarning tokenWarning,
                            Clock clock) {
        this.policy = policy;
        this.history = history;
        this.token = token;
        this.tokenWarning = tokenWarning;
        this.clock = clock;
    }

    @Override
    public ControlDefinition definition() {
        return new ControlDefinition(ID, VERSION, "change-policy v" + policy.version());
    }

    @Override
    public Examination examine() {
        Examination changes = policy.examine(history.changes(), history.protection());
        TokenHealth health = token.health();
        Instant now = clock.instant();
        health.warning(now, tokenWarning.before()).ifPresent(warning -> LOG.warn(
                "The token of a control's source needs attention: control={}, source={}, warning={}, expiresAt={}", ID,
                health.source().id(), warning, health.expiresAt().orElse(null)));
        return changes.withEvidence(health.asEvidence(now, tokenWarning.before()));
    }
}
