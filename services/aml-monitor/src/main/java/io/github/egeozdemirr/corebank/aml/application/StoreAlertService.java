package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.domain.alert.InvalidAlertException;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.rule.RegisteredRuleVersion;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stores a raised alert once (ADR-0010, ADR-0028), tied to the rule version it names: the version must be registered
 * with the same parameter digest. The alert and the event's id are written in one transaction.
 */
@Service
public class StoreAlertService {

    private final AlertStore alerts;
    private final ProcessedEvents processedEvents;
    private final RuleVersionStore ruleVersions;
    private final Clock clock;

    public StoreAlertService(AlertStore alerts, ProcessedEvents processedEvents, RuleVersionStore ruleVersions,
                             Clock clock) {
        this.alerts = alerts;
        this.processedEvents = processedEvents;
        this.ruleVersions = ruleVersions;
        this.clock = clock;
    }

    /** @return whether the alert was new; false for a redelivered event or a match raised twice */
    @Transactional
    public boolean store(EventId eventId, Alert alert) {
        if (processedEvents.isProcessed(eventId)) {
            return false;
        }
        RegisteredRuleVersion version = ruleVersions.find(alert.rule())
                .orElseThrow(() -> new RuleVersionNotRegisteredException(alert.rule()));
        if (!version.digest().equals(alert.parameterDigest())) {
            throw new InvalidAlertException("the alert's parameter digest is not its rule version's");
        }
        boolean added = alerts.addIfAbsent(alert, eventId, clock.instant());
        processedEvents.markProcessed(eventId, clock.instant());
        return added;
    }
}
