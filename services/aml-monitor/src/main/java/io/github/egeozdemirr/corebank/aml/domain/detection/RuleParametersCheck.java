package io.github.egeozdemirr.corebank.aml.domain.detection;

import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleParameters;
import java.util.Objects;

/** Checks shared by the rules' constructors. */
final class RuleParametersCheck {

    private RuleParametersCheck() {
    }

    /** The definition, if the parameters are its own: a rule never runs with parameters of another version. */
    static RuleDefinition own(RuleDefinition definition, RuleParameters parameters) {
        Objects.requireNonNull(definition, "definition");
        if (!definition.parameters().equals(parameters)) {
            throw new IllegalArgumentException("the parameters are not the definition's");
        }
        return definition;
    }
}
