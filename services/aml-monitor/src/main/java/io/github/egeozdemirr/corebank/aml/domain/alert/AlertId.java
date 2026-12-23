package io.github.egeozdemirr.corebank.aml.domain.alert;

import io.github.egeozdemirr.corebank.aml.domain.rule.RuleReference;
import java.util.Objects;
import java.util.UUID;

/** An alert's id, derived from the rule version, the account and the window: the same match is one alert. */
public record AlertId(UUID value) {

    public AlertId {
        Objects.requireNonNull(value, "value");
    }

    /** The id of a rule version's match on an account in a window: the same match always gets the same id. */
    public static AlertId of(RuleReference rule, AccountId account, DetectionWindow window) {
        return new AlertId(NameBasedUuid.of("alert\nrule=" + rule + "\naccount=" + account + "\nfrom="
                + window.from() + "\nuntil=" + window.until() + "\n"));
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
