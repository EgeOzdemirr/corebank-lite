package io.github.egeozdemirr.corebank.aml.domain.rule;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.MatchThreshold;
import java.util.List;
import java.util.Objects;

/**
 * R05, sanctions screening (ADR-0031): the similarity from which a party's name is taken to be a listed name. It is
 * chosen from the precision and recall curve of the labelled name variants, which NameMatchingCalibrationTest keeps
 * equal to this parameter.
 */
public record SanctionsScreeningParameters(MatchThreshold matchThreshold) implements RuleParameters {

    public static final RuleId RULE = new RuleId("R05");

    public SanctionsScreeningParameters {
        Objects.requireNonNull(matchThreshold, "matchThreshold");
    }

    @Override
    public RuleId ruleId() {
        return RULE;
    }

    @Override
    public List<Parameter> values() {
        return List.of(new Parameter("match-threshold", matchThreshold.toString()));
    }
}
