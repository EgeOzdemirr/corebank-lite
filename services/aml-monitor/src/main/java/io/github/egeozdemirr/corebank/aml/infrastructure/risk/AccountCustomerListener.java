package io.github.egeozdemirr.corebank.aml.infrastructure.risk;

import io.github.egeozdemirr.corebank.aml.application.RecordAccountCustomerService;
import io.github.egeozdemirr.corebank.aml.infrastructure.risk.AccountOpenedReader.OpenedAccount;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Records which customer each account belongs to (ADR-0028): a plain consumer of its own group under ADR-0010, apart
 * from detection, whose state holds no customer. Invalid events go to the dead-letter topic, everything else is
 * retried until it succeeds; the error handler is the alert store's.
 */
@Component
class AccountCustomerListener {

    static final String LISTENER_ID = "account-customers";
    /** ADR-0010's corebank.&lt;service&gt;.&lt;purpose&gt;; an annotation needs a constant. */
    static final String GROUP = "corebank.aml-monitor.account-customers";
    /** {@code EventCatalog.ACCOUNT_OPENED_V1}'s topic (AccountCustomerListenerTest). */
    static final String TOPIC = "banking.accounts.opened.v1";

    private final AccountOpenedReader reader;
    private final RecordAccountCustomerService recordAccountCustomer;

    AccountCustomerListener(AccountOpenedReader reader, RecordAccountCustomerService recordAccountCustomer) {
        this.reader = reader;
        this.recordAccountCustomer = recordAccountCustomer;
    }

    @KafkaListener(id = LISTENER_ID, groupId = GROUP, topics = TOPIC)
    void onAccountOpened(ConsumerRecord<String, String> message) {
        OpenedAccount opened = reader.read(message.value());
        recordAccountCustomer.record(opened.eventId(), opened.account(), opened.customer(), opened.openedAt());
    }
}
