package io.github.egeozdemirr.corebank.aml.domain.risk;

import java.io.Serial;

/**
 * A risk score model version configured with another half-life than it was registered with. The service does not
 * start with one: a stored score names its model version, which must mean the same half-life for every score.
 */
public final class RiskScoreModelConflictException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    public RiskScoreModelConflictException(RiskScoreModel configured, RiskScoreModel registered) {
        super("risk score model v" + configured.version() + " was registered with a half-life of "
                + registered.halfLife() + ", not " + configured.halfLife()
                + "; a changed half-life needs a new version");
    }
}
