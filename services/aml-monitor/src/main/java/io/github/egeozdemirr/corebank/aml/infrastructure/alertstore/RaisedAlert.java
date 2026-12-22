package io.github.egeozdemirr.corebank.aml.infrastructure.alertstore;

import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsMatch;
import java.util.Objects;
import java.util.Optional;

/** An {@code AmlAlertRaised} event read into the service's model, with the listed entry an R05 alert matched. */
record RaisedAlert(EventId eventId, Alert alert, Optional<SanctionsMatch> sanctionsMatch) {

    RaisedAlert {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(alert, "alert");
        Objects.requireNonNull(sanctionsMatch, "sanctionsMatch");
    }
}
