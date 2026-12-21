package io.github.egeozdemirr.corebank.aml.infrastructure.risk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.InvalidEventException;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.InvalidEventException.Violation;
import io.github.egeozdemirr.corebank.aml.infrastructure.risk.AccountOpenedReader.OpenedAccount;
import io.github.egeozdemirr.corebank.aml.support.TestMessages;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class AccountOpenedReaderTest {

    private final AccountOpenedReader reader = new AccountOpenedReader(JsonMapper.builder().build());
    private final UUID eventId = UUID.randomUUID();
    private final UUID accountId = UUID.randomUUID();
    private final UUID customerId = UUID.randomUUID();
    private final String message = TestMessages.accountOpened(eventId, accountId, customerId,
            TestMessages.OCCURRED_AT);

    @Test
    void readsTheAccountItsCustomerAndTheTime() {
        OpenedAccount opened = reader.read(message);

        assertThat(opened.eventId().value()).isEqualTo(eventId);
        assertThat(opened.account().value()).isEqualTo(accountId);
        assertThat(opened.customer().value()).isEqualTo(customerId);
        assertThat(opened.openedAt()).isEqualTo(TestMessages.OCCURRED_AT);
    }

    /** The holder's name and the IBAN are not this reader's business: an opening without them is still read. */
    @Test
    void doesNotNeedTheHoldersNameOrIban() {
        String withoutPersonalData = TestMessages.withPayloadField(
                TestMessages.withPayloadField(message, "holderName", null), "iban", null);

        assertThat(reader.read(withoutPersonalData).customer().value()).isEqualTo(customerId);
    }

    @Test
    void refusesAMissingOrInvalidCustomer_withoutQuotingTheEvent() {
        assertRefused(TestMessages.withPayloadField(message, "customerId", null), Violation.MISSING_FIELD);
        assertRefused(TestMessages.withPayloadField(message, "customerId", "not a uuid"), Violation.INVALID_FIELD);
    }

    @Test
    void refusesAnotherEventType() {
        assertThatThrownBy(() -> reader.read(TestMessages.withEnvelopeField(message, "eventType",
                EventCatalog.TRANSFER_POSTED_V1.eventType())))
                .isInstanceOfSatisfying(InvalidEventException.class,
                        refused -> assertThat(refused.violation()).isEqualTo(Violation.EVENT_TYPE_MISMATCH));
    }

    @Test
    void listensToTheCatalogsTopicInAGroupOfItsOwn() {
        assertThat(AccountCustomerListener.TOPIC).isEqualTo(EventCatalog.ACCOUNT_OPENED_V1.topic());
        assertThat(AccountCustomerListener.GROUP).startsWith("corebank.aml-monitor.");
    }

    private void assertRefused(String invalid, Violation violation) {
        assertThatThrownBy(() -> reader.read(invalid))
                .isInstanceOfSatisfying(InvalidEventException.class,
                        refused -> assertThat(refused.violation()).isEqualTo(violation))
                .hasMessageContaining("customerId")
                .hasMessageNotContaining(TestMessages.HOLDER_NAME)
                .hasMessageNotContaining(TestMessages.SOURCE_IBAN);
    }
}
