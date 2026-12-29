package io.github.egeozdemirr.corebank.aml.infrastructure.alertstore;

import io.github.egeozdemirr.corebank.aml.application.StoreAlertService;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsAlert;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * The alert store (ADR-0028): a plain consumer that stores every raised alert under ADR-0010. The consumer group comes
 * from {@code spring.kafka.consumer.group-id}; invalid events go to the dead-letter topic, everything else is retried
 * until it succeeds.
 */
@Component
class AlertListener {

    static final String LISTENER_ID = "alert-store";
    /** {@code EventCatalog.AML_ALERT_RAISED_V1}'s topic; an annotation needs a constant (AlertListenerTest). */
    static final String TOPIC = "banking.aml.alerts.v1";

    private final AlertReader reader;
    private final StoreAlertService storeAlertService;
    private final StoredAlertMetrics metrics;

    AlertListener(AlertReader reader, StoreAlertService storeAlertService, StoredAlertMetrics metrics) {
        this.reader = reader;
        this.storeAlertService = storeAlertService;
        this.metrics = metrics;
    }

    @KafkaListener(id = LISTENER_ID, idIsGroup = false, topics = TOPIC)
    void onAlert(ConsumerRecord<String, String> message) {
        RaisedAlert raised = reader.read(message.value());
        if (store(raised)) {
            metrics.stored(raised.alert().rule().ruleId());
        }
    }

    private boolean store(RaisedAlert raised) {
        return raised.sanctionsMatch()
                .map(match -> storeAlertService.store(raised.eventId(), new SanctionsAlert(raised.alert(), match)))
                .orElseGet(() -> storeAlertService.store(raised.eventId(), raised.alert()));
    }
}
