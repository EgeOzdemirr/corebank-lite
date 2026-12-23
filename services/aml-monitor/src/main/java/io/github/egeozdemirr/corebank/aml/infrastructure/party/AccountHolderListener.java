package io.github.egeozdemirr.corebank.aml.infrastructure.party;

import io.github.egeozdemirr.corebank.aml.application.RecordAccountHolderService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Stores the holder of every opened account for re-screening (ADR-0031, K7): a plain consumer under ADR-0010, in a
 * group of its own, so that it also reads the openings Kafka still keeps from before it existed. Invalid events go to
 * the dead-letter topic, everything else is retried until it succeeds; the error handler is the alert store's.
 */
@Component
class AccountHolderListener {

    static final String LISTENER_ID = "account-holders";
    /** ADR-0010's corebank.&lt;service&gt;.&lt;purpose&gt;; an annotation needs a constant. */
    static final String GROUP = "corebank.aml-monitor.account-holders";
    /** {@code EventCatalog.ACCOUNT_OPENED_V1}'s topic (AccountHolderReaderTest). */
    static final String TOPIC = "banking.accounts.opened.v1";

    private final AccountHolderReader reader;
    private final RecordAccountHolderService recordAccountHolder;

    AccountHolderListener(AccountHolderReader reader, RecordAccountHolderService recordAccountHolder) {
        this.reader = reader;
        this.recordAccountHolder = recordAccountHolder;
    }

    @KafkaListener(id = LISTENER_ID, groupId = GROUP, topics = TOPIC)
    void onAccountOpened(ConsumerRecord<String, String> message) {
        recordAccountHolder.record(reader.read(message.value()));
    }
}
