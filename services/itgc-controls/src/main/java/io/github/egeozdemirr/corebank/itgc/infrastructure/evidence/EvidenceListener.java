package io.github.egeozdemirr.corebank.itgc.infrastructure.evidence;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Keeps what the controls test about each event (ADR-0010, ADR-0033). Invalid events go to the dead-letter topic and
 * are on record as untested; everything else is retried until it succeeds.
 */
@Component
class EvidenceListener {

    static final String LISTENER_ID = "evidence";

    private final EvidenceReaders readers;

    EvidenceListener(EvidenceReaders readers) {
        this.readers = readers;
    }

    @KafkaListener(id = LISTENER_ID, idIsGroup = false, topics = "#{@evidenceReaders.topics()}")
    void onEvent(ConsumerRecord<String, String> message) {
        readers.store(message);
    }
}
