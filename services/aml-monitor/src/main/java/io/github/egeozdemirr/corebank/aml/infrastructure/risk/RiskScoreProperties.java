package io.github.egeozdemirr.corebank.aml.infrastructure.risk;

import io.github.egeozdemirr.corebank.aml.domain.risk.RiskScoreModel;
import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code corebank.aml.risk-score}: the model in force (aml-rules.yml, beside the rules' weights) and the job that
 * calculates the scores (application.yml). A missing or invalid value stops the start.
 *
 * @param model         the model version and its half-life
 * @param interval      how often every customer's score is calculated again
 * @param initialDelay  wait after the start before the first run
 * @param lockAtMostFor how long a run's lock holds if its instance dies
 */
@ConfigurationProperties("corebank.aml.risk-score")
public record RiskScoreProperties(Model model, Duration interval, Duration initialDelay, Duration lockAtMostFor) {

    public RiskScoreProperties {
        Objects.requireNonNull(model, "corebank.aml.risk-score.model");
        Objects.requireNonNull(interval, "corebank.aml.risk-score.interval");
        Objects.requireNonNull(initialDelay, "corebank.aml.risk-score.initial-delay");
        Objects.requireNonNull(lockAtMostFor, "corebank.aml.risk-score.lock-at-most-for");
    }

    /** {@code corebank.aml.risk-score.model}: a version is fixed once registered, like a rule version. */
    public record Model(int version, Duration halfLife) {

        public RiskScoreModel toModel() {
            return new RiskScoreModel(version, halfLife);
        }
    }
}
