package io.github.egeozdemirr.corebank.aml.infrastructure.party;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.AccountHolder;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.InvalidEventException;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.InvalidEventException.Violation;
import io.github.egeozdemirr.corebank.aml.support.TestMessages;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class AccountHolderReaderTest {

    private final AccountHolderReader reader = new AccountHolderReader(JsonMapper.builder().build());
    private final UUID eventId = UUID.randomUUID();
    private final UUID accountId = UUID.randomUUID();
    private final String message = TestMessages.accountOpened(eventId, accountId, TestMessages.OCCURRED_AT);

    @Test
    void readsTheAccountItsCurrencyTheOpeningAndTheName() {
        AccountHolder holder = reader.read(message);

        assertThat(holder.account().value()).isEqualTo(accountId);
        assertThat(holder.opening().value()).isEqualTo(eventId);
        assertThat(holder.currency().getCurrencyCode()).isEqualTo("TRY");
        assertThat(holder.name().value()).isEqualTo(TestMessages.HOLDER_NAME);
    }

    /** What re-screening does not need is not read: an opening without it is still stored. */
    @Test
    void doesNotNeedTheIbanOrTheCustomer() {
        String without = TestMessages.withPayloadField(TestMessages.withPayloadField(message, "iban", null),
                "customerId", null);

        assertThat(reader.read(without).account().value()).isEqualTo(accountId);
    }

    @Test
    void refusesAMissingNameOrInvalidCurrency_withoutQuotingTheEvent() {
        assertRefused(TestMessages.withPayloadField(message, "holderName", null), Violation.MISSING_FIELD,
                "holderName");
        assertRefused(TestMessages.withPayloadField(message, "currency", "lira"), Violation.INVALID_FIELD,
                "currency");
    }

    @Test
    void refusesAnotherEventType() {
        assertRefused(TestMessages.withEnvelopeField(message, "eventType",
                EventCatalog.TRANSFER_POSTED_V1.eventType()), Violation.EVENT_TYPE_MISMATCH, "eventType");
    }

    @Test
    void listensToTheCatalogsTopicInAGroupOfItsOwn() {
        assertThat(AccountHolderListener.TOPIC).isEqualTo(EventCatalog.ACCOUNT_OPENED_V1.topic());
        assertThat(AccountHolderListener.GROUP).startsWith("corebank.aml-monitor.");
    }

    private void assertRefused(String invalid, Violation violation, String field) {
        assertThatThrownBy(() -> reader.read(invalid))
                .isInstanceOfSatisfying(InvalidEventException.class,
                        refused -> assertThat(refused.violation()).isEqualTo(violation))
                .hasMessageContaining(field)
                .hasMessageNotContaining(TestMessages.HOLDER_NAME)
                .hasMessageNotContaining(TestMessages.SOURCE_IBAN);
    }
}
