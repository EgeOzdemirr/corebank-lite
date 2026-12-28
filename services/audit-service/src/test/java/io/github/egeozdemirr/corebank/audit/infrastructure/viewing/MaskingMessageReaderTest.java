package io.github.egeozdemirr.corebank.audit.infrastructure.viewing;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import io.github.egeozdemirr.corebank.audit.domain.trail.ChainHash;
import io.github.egeozdemirr.corebank.audit.domain.trail.ChainHead;
import io.github.egeozdemirr.corebank.audit.domain.trail.EncryptedPayload;
import io.github.egeozdemirr.corebank.audit.domain.trail.PlaintextPayload;
import io.github.egeozdemirr.corebank.audit.domain.trail.StoredPayload;
import io.github.egeozdemirr.corebank.audit.infrastructure.crypto.CryptoFixtures;
import io.github.egeozdemirr.corebank.audit.infrastructure.crypto.ProtectedColumn;
import io.github.egeozdemirr.corebank.audit.support.TestEvents;
import io.github.egeozdemirr.corebank.audit.support.TestKeys;
import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(OutputCaptureExtension.class)
class MaskingMessageReaderTest {

    private static final String SOURCE_IBAN = "TR330009999900000000001234";
    private static final String TARGET_IBAN = "TR560009999900000000005678";
    private static final String BENEFICIARY = "Ayşe Yılmaz";
    /** A transfer event as transfer-service publishes it (contracts: transfer-details.v1). */
    private static final String TRANSFER_MESSAGE = """
            {"eventId":"%s","eventType":"TransferRequested","schemaVersion":1,"correlationId":"corr-1",
             "actorUserId":"maker-1","payload":{"transferId":"t-1","sourceIban":"%s","targetIban":"%s",
             "beneficiaryName":"%s","amount":{"amount":"150.00","currency":"TRY"},"makerUserId":"maker-1",
             "checkerUserId":null,"approvalRequired":false,"notes":["%s"]}}""";

    private final FieldCipher cipher = CryptoFixtures.cipher(TestKeys.PAYLOAD_KEYS);
    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final MaskingMessageReader reader = new MaskingMessageReader(
            CryptoFixtures.storedMessages(TestKeys.PAYLOAD_KEYS), jsonMapper);

    @Test
    void encryptedMessage_isDecryptedAndEveryIbanAndNameMasked() {
        UUID eventId = UUID.randomUUID();
        String message = transferMessage(eventId);

        String masked = reader.maskedMessageOf(record(eventId, encrypted(eventId, message))).orElseThrow();

        assertThat(masked).doesNotContain(SOURCE_IBAN, TARGET_IBAN, BENEFICIARY, "Ayşe", "Yılmaz");
        assertThat(jsonMapper.readTree(masked).get("payload").get("sourceIban").asString())
                .isEqualTo("TR** **** **** **** **** ** 1234");
        assertThat(jsonMapper.readTree(masked).get("payload").get("beneficiaryName").asString())
                .isEqualTo("A*** Y***");
        assertThat(jsonMapper.readTree(masked).get("payload").get("notes").get(0).asString())
                .isEqualTo("TR** **** **** **** **** ** 5678");
    }

    @Test
    void everythingElse_isKeptAsPublished() {
        UUID eventId = UUID.randomUUID();

        String masked = reader.maskedMessageOf(record(eventId, encrypted(eventId, transferMessage(eventId))))
                .orElseThrow();

        assertThat(jsonMapper.readTree(masked).get("payload").get("amount").get("amount").asString())
                .isEqualTo("150.00");
        assertThat(jsonMapper.readTree(masked).get("payload").get("checkerUserId").isNull()).isTrue();
        assertThat(jsonMapper.readTree(masked).get("payload").get("approvalRequired").asBoolean()).isFalse();
        assertThat(jsonMapper.readTree(masked).get("eventId").asString()).isEqualTo(eventId.toString());
        assertThat(jsonMapper.readTree(masked).get("payload").get("makerUserId").asString()).isEqualTo("maker-1");
    }

    /** Records from before ADR-0014 hold the message in plaintext; they are masked the same way. */
    @Test
    void plaintextMessage_isMaskedToo() {
        UUID eventId = UUID.randomUUID();

        String masked = reader.maskedMessageOf(record(eventId, new PlaintextPayload(transferMessage(eventId))))
                .orElseThrow();

        assertThat(masked).doesNotContain(SOURCE_IBAN, TARGET_IBAN, BENEFICIARY);
    }

    @Test
    void messageEncryptedForAnotherEvent_isUnreadableAndLoggedWithoutContent(CapturedOutput output) {
        UUID eventId = UUID.randomUUID();
        UUID otherEvent = UUID.randomUUID();

        assertThat(reader.maskedMessageOf(record(eventId, encrypted(otherEvent, transferMessage(otherEvent)))))
                .isEmpty();
        assertThat(output.getAll()).contains("Audit record 7 has no readable message (FieldProtectionException)")
                .doesNotContain(SOURCE_IBAN, BENEFICIARY);
    }

    @Test
    void messageThatIsNoJson_isUnreadable(CapturedOutput output) {
        UUID eventId = UUID.randomUUID();

        assertThat(reader.maskedMessageOf(record(eventId, new PlaintextPayload("not json " + SOURCE_IBAN))))
                .isEmpty();
        assertThat(output.getAll()).doesNotContain(SOURCE_IBAN);
    }

    private static String transferMessage(UUID eventId) {
        return TRANSFER_MESSAGE.formatted(eventId, SOURCE_IBAN, TARGET_IBAN, BENEFICIARY, TARGET_IBAN);
    }

    private EncryptedPayload encrypted(UUID eventId, String message) {
        return new EncryptedPayload(cipher.encrypt(message, ProtectedColumn.AUDIT_RECORD_PAYLOAD, eventId));
    }

    private static AuditRecord record(UUID eventId, StoredPayload payload) {
        ChainHash anyHash = ChainHead.GENESIS.hash();
        return new AuditRecord(7, TestEvents.envelope(eventId), payload, Instant.parse("2026-12-08T10:00:00Z"),
                anyHash, anyHash);
    }
}
