package io.github.egeozdemirr.corebank.aml.domain.rule;

/** A version of a rule's parameters. A changed parameter or weight is a new version, never a changed one. */
public record RuleVersion(int number) {

    private static final int FIRST = 1;

    public RuleVersion {
        if (number < FIRST) {
            throw new IllegalArgumentException("a rule version is a positive number");
        }
    }

    @Override
    public String toString() {
        return Integer.toString(number);
    }
}
