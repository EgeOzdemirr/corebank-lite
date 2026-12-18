package io.github.egeozdemirr.corebank.aml.infrastructure.party;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.InvalidEventException;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.InvalidEventException.Violation;
import io.github.egeozdemirr.corebank.aml.infrastructure.party.TransferPartiesReader.PostedParties;
import io.github.egeozdemirr.corebank.aml.support.TestMessages;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class TransferPartiesReaderTest {

    private final TransferPartiesReader reader = new TransferPartiesReader(JsonMapper.builder().build());
    private final UUID eventId = UUID.randomUUID();
    private final UUID transferId = UUID.randomUUID();
    private final String message = TestMessages.transfer(eventId, transferId, UUID.randomUUID(), UUID.randomUUID(),
            "1000.00", TestMessages.OCCURRED_AT);

    @Test
    void readsTheTransfersIdTimeIbansAndBeneficiaryName() {
        PostedParties posted = reader.read(message);

        assertThat(posted.eventId().value()).isEqualTo(eventId);
        assertThat(posted.parties().transferId().value()).isEqualTo(transferId);
        assertThat(posted.parties().occurredAt()).isEqualTo(TestMessages.OCCURRED_AT);
        assertThat(posted.parties().sourceIban().value()).isEqualTo(TestMessages.SOURCE_IBAN);
        assertThat(posted.parties().targetIban().value()).isEqualTo(TestMessages.TARGET_IBAN);
        assertThat(posted.parties().beneficiaryName().value()).isEqualTo(TestMessages.BENEFICIARY_NAME);
    }

    /** The message names the field, never the value: events carry IBANs and names. */
    @Test
    void refusesAnInvalidIban_withoutQuotingIt() {
        assertRefused(TestMessages.withPayloadField(message, "targetIban", "TR99"), Violation.INVALID_FIELD,
                "targetIban");
    }

    @Test
    void refusesAMissingOrBlankName() {
        assertRefused(TestMessages.withPayloadField(message, "beneficiaryName", " "), Violation.INVALID_FIELD,
                "beneficiaryName");
        assertRefused(TestMessages.withPayloadField(message, "beneficiaryName", null), Violation.MISSING_FIELD,
                "beneficiaryName");
    }

    @Test
    void refusesAnotherEventTypeOrSchemaVersion() {
        assertRefused(TestMessages.withEnvelopeField(message, "eventType", EventCatalog.ACCOUNT_OPENED_V1.eventType()),
                Violation.EVENT_TYPE_MISMATCH, "eventType");
        assertRefused(TestMessages.withEnvelopeField(message, "schemaVersion", 2), Violation.SCHEMA_VERSION_MISMATCH,
                "schemaVersion");
    }

    @Test
    void refusesWhatIsNotAJsonObject() {
        assertRefused("[]", Violation.MALFORMED_JSON, "message");
        assertRefused("{not json", Violation.MALFORMED_JSON, "message");
        assertRefused("", Violation.MISSING_FIELD, "message");
    }

    private void assertRefused(String invalid, Violation violation, String field) {
        assertThatThrownBy(() -> reader.read(invalid))
                .isInstanceOfSatisfying(InvalidEventException.class,
                        refused -> assertThat(refused.violation()).isEqualTo(violation))
                .hasMessageContaining(field)
                .hasMessageNotContaining(TestMessages.SOURCE_IBAN)
                .hasMessageNotContaining(TestMessages.BENEFICIARY_NAME);
    }
}
