package io.github.egeozdemirr.corebank.aml.domain.alert;

import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.rule.Money;
import io.github.egeozdemirr.corebank.aml.domain.rule.ParameterDigest;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleReference;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleWeight;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/**
 * A rule's match (ADR-0028): the rule version and its parameter digest, the account, the events that triggered it and
 * the transfers among them, in event-time order and each once, and the facts the rule computed. Identifiers, amounts
 * and the score only: no name or IBAN.
 */
public record Alert(
        AlertId alertId, RuleReference rule, ParameterDigest parameterDigest, AccountId accountId,
        List<EventId> triggeringEvents, List<TransferId> transfers, DetectionWindow window, int transferCount,
        Money totalAmount, Money thresholdAmount, RuleWeight score, Instant detectedAt) {

    public Alert {
        Objects.requireNonNull(alertId, "alertId");
        Objects.requireNonNull(rule, "rule");
        Objects.requireNonNull(parameterDigest, "parameterDigest");
        Objects.requireNonNull(accountId, "accountId");
        triggeringEvents = List.copyOf(Objects.requireNonNull(triggeringEvents, "triggeringEvents"));
        transfers = List.copyOf(Objects.requireNonNull(transfers, "transfers"));
        requireEachOnce(triggeringEvents, "triggering events");
        requireEachOnce(transfers, "transfers");
        Objects.requireNonNull(window, "window");
        Objects.requireNonNull(totalAmount, "totalAmount");
        Objects.requireNonNull(thresholdAmount, "thresholdAmount");
        Objects.requireNonNull(score, "score");
        Objects.requireNonNull(detectedAt, "detectedAt");
        if (triggeringEvents.isEmpty()) {
            throw new InvalidAlertException("an alert keeps the events that triggered it");
        }
        if (transferCount < 0) {
            throw new InvalidAlertException("a transfer count is never negative");
        }
        if (!totalAmount.currency().equals(thresholdAmount.currency())) {
            throw new InvalidAlertException("an alert's amounts share one currency");
        }
    }

    private static void requireEachOnce(List<?> identifiers, String name) {
        if (new HashSet<>(identifiers).size() != identifiers.size()) {
            throw new InvalidAlertException("an alert names each of its " + name + " once");
        }
    }
}
