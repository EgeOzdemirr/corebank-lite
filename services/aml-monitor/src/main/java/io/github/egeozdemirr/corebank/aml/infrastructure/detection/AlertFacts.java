package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import java.util.List;
import java.util.UUID;

/** What a match rests on, as the contracts write it; an alert and a suppressed match say it alike. */
final class AlertFacts {

    private AlertFacts() {
    }

    static List<UUID> triggeringEventIds(Alert alert) {
        return alert.triggeringEvents().stream().map(EventId::value).toList();
    }

    static List<UUID> transferIds(Alert alert) {
        return alert.transfers().stream().map(TransferId::value).toList();
    }
}
