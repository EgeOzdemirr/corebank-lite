package io.github.egeozdemirr.corebank.aml.domain.rule;

import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * One version of one rule as configured: its weight and its parameters. Its canonical text names the rule, the
 * version, the weight and every parameter in a fixed order, one per line; its digest is that text's SHA-256.
 */
public record RuleDefinition(RuleVersion version, RuleWeight weight, RuleParameters parameters) {

    private static final String LINE_END = "\n";

    public RuleDefinition {
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(weight, "weight");
        Objects.requireNonNull(parameters, "parameters");
    }

    public RuleId ruleId() {
        return parameters.ruleId();
    }

    public RuleReference reference() {
        return new RuleReference(ruleId(), version);
    }

    public String canonicalText() {
        Stream<Parameter> identity = Stream.of(new Parameter("rule", ruleId()), new Parameter("version", version),
                new Parameter("weight", weight));
        return Stream.concat(identity, parameters.values().stream())
                .map(parameter -> parameter.name() + "=" + parameter.value() + LINE_END)
                .collect(Collectors.joining());
    }

    public ParameterDigest digest() {
        return ParameterDigest.of(canonicalText());
    }
}
