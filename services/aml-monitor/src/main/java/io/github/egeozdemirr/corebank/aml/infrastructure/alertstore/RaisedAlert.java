package io.github.egeozdemirr.corebank.aml.infrastructure.alertstore;

import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;

/** An {@code AmlAlertRaised} event read into the service's model. */
record RaisedAlert(EventId eventId, Alert alert) {
}
