package io.github.egeozdemirr.corebank.aml.infrastructure.outbox;

import io.github.egeozdemirr.corebank.aml.application.RescreeningAlerts;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsAlert;
import io.github.egeozdemirr.corebank.aml.infrastructure.detection.AlertMessages;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.outbox.OutboxMessage;
import io.github.egeozdemirr.corebank.outbox.OutboxWriter;
import java.nio.charset.StandardCharsets;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Publishes the alerts of a re-screening through the outbox (ADR-0007, ADR-0031) as the same {@code AmlAlertRaised}
 * events detection raises, on the same topic, so the alert store and the audit trail read them alike. The actor is
 * {@value #ACTOR} (ADR-0008).
 */
@Component
class OutboxRescreeningAlerts implements RescreeningAlerts {

    static final String ACTOR = "system:aml-rescreening";
    private static final EventCatalog DEFINITION = EventCatalog.AML_ALERT_RAISED_V1;
    private static final String AGGREGATE = "AmlAlert";

    private final OutboxWriter writer;
    private final AlertMessages messages;

    OutboxRescreeningAlerts(OutboxWriter writer, JsonMapper jsonMapper) {
        this.writer = writer;
        this.messages = AlertMessages.raisedBy(ACTOR, jsonMapper);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void raise(SanctionsAlert alert) {
        writer.append(new OutboxMessage(AlertMessages.eventIdOf(alert).value(), DEFINITION.eventType(),
                DEFINITION.schemaVersion(), DEFINITION.topic(), alert.alert().accountId().toString(), AGGREGATE,
                alert.alert().alertId().value(), new String(messages.write(alert), StandardCharsets.UTF_8),
                alert.alert().detectedAt()));
    }
}
