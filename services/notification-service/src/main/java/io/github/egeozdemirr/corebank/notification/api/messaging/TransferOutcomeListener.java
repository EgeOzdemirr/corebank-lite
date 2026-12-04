package io.github.egeozdemirr.corebank.notification.api.messaging;

import io.github.egeozdemirr.corebank.notification.application.NotifyTransferOutcomeService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Notifies the holders of every posted or failed transfer (ADR-0010). The consumer group comes from
 * {@code spring.kafka.consumer.group-id}; invalid events go to the dead-letter topic, everything else is retried until
 * it succeeds.
 */
@Component
class TransferOutcomeListener {

    static final String LISTENER_ID = "transfer-notifications";

    private final TransferOutcomeReader reader;
    private final NotifyTransferOutcomeService notifyTransferOutcomeService;

    TransferOutcomeListener(TransferOutcomeReader reader, NotifyTransferOutcomeService notifyTransferOutcomeService) {
        this.reader = reader;
        this.notifyTransferOutcomeService = notifyTransferOutcomeService;
    }

    @KafkaListener(id = LISTENER_ID, idIsGroup = false, topics = "#{@" + NotifiedTopics.BEAN_NAME + ".names()}")
    void onTransferOutcome(ConsumerRecord<String, String> message) {
        notifyTransferOutcomeService.notifyHolders(reader.read(message.topic(), message.value()));
    }
}
