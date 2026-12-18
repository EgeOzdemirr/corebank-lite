package io.github.egeozdemirr.corebank.aml.infrastructure.party;

import io.github.egeozdemirr.corebank.aml.application.HoldPartiesService;
import io.github.egeozdemirr.corebank.aml.infrastructure.party.TransferPartiesReader.PostedParties;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * The holding consumer (ADR-0030): a plain consumer of its own group that holds the parties of every posted transfer
 * under ADR-0010, apart from detection, which never reads names or IBANs (ADR-0028). Invalid events go to the
 * dead-letter topic, everything else is retried until it succeeds; the error handler is the alert store's.
 */
@Component
class PartyListener {

    static final String LISTENER_ID = "party-hold";
    /** ADR-0010's corebank.&lt;service&gt;.&lt;purpose&gt;; an annotation needs a constant. */
    static final String GROUP = "corebank.aml-monitor.party-hold";
    /** {@code EventCatalog.TRANSFER_POSTED_V1}'s topic (PartyListenerTest). */
    static final String TOPIC = "banking.transfers.posted.v1";

    private final TransferPartiesReader reader;
    private final HoldPartiesService holdPartiesService;

    PartyListener(TransferPartiesReader reader, HoldPartiesService holdPartiesService) {
        this.reader = reader;
        this.holdPartiesService = holdPartiesService;
    }

    @KafkaListener(id = LISTENER_ID, groupId = GROUP, topics = TOPIC)
    void onTransferPosted(ConsumerRecord<String, String> message) {
        PostedParties posted = reader.read(message.value());
        holdPartiesService.hold(posted.eventId(), posted.parties());
    }
}
