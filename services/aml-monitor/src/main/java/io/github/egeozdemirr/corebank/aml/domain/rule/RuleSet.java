package io.github.egeozdemirr.corebank.aml.domain.rule;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** The rule versions in force: one version of each rule. */
public record RuleSet(List<RuleDefinition> definitions) {

    public RuleSet {
        definitions = List.copyOf(Objects.requireNonNull(definitions, "definitions"));
        Set<RuleId> seen = new HashSet<>();
        for (RuleDefinition definition : definitions) {
            if (!seen.add(definition.ruleId())) {
                throw new IllegalArgumentException("rule " + definition.ruleId() + " is in force twice");
            }
        }
    }

    /** The version in force of the rule. */
    public RuleDefinition definitionOf(RuleId ruleId) {
        return definitions.stream().filter(definition -> definition.ruleId().equals(ruleId)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("rule " + ruleId + " is not in force"));
    }

    public List<RuleReference> references() {
        return definitions.stream().map(RuleDefinition::reference).toList();
    }
}
