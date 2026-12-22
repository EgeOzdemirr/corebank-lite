package io.github.egeozdemirr.corebank.aml.domain.rule;

import java.util.List;

/**
 * The parameters of one rule, typed. Each rule has its own value object; a new rule adds one (ADR-0028). Thresholds
 * come from versioned configuration, never from code.
 */
public sealed interface RuleParameters
        permits StructuringParameters, PassThroughParameters, DormantAccountParameters, NewAccountParameters,
        RoundTripParameters, SanctionsScreeningParameters {

    /** The rule these parameters belong to. */
    RuleId ruleId();

    /** The values in a fixed order, each in its canonical text. */
    List<Parameter> values();
}
