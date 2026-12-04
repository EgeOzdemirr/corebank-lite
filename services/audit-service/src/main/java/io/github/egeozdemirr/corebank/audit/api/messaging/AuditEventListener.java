package io.github.egeozdemirr.corebank.audit.api.messaging;

import io.github.egeozdemirr.corebank.audit.application.RecordAuditEventService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Feeds every published event into the audit trail (ADR-0010). The consumer group comes from
 * {@code spring.kafka.consumer.group-id}; failures are handled by the container's error handler: invalid events go to
 * the dead-letter topic, everything else is retried until it succeeds.
 */
@Component
class AuditEventListener {

    static final String LISTENER_ID = "audit-trail";

    private final EnvelopeReader envelopeReader;
    private final RecordAuditEventService recordAuditEventService;

    AuditEventListener(EnvelopeReader envelopeReader, RecordAuditEventService recordAuditEventService) {
        this.envelopeReader = envelopeReader;
        this.recordAuditEventService = recordAuditEventService;
    }

    @KafkaListener(id = LISTENER_ID, idIsGroup = false, topics = "#{@" + AuditedTopics.BEAN_NAME + ".names()}")
    void onEvent(ConsumerRecord<String, String> message) {
        recordAuditEventService.record(envelopeReader.read(message.topic(), message.value()));
    }
}
