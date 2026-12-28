package io.github.egeozdemirr.corebank.audit.infrastructure.subject;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.audit.domain.subject.RecordSubjects;
import io.github.egeozdemirr.corebank.audit.domain.subject.Subject;
import io.github.egeozdemirr.corebank.audit.domain.subject.SubjectType;
import io.github.egeozdemirr.corebank.audit.domain.subject.UnindexedReason;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditedEvent;
import io.github.egeozdemirr.corebank.audit.domain.trail.ChainHead;
import io.github.egeozdemirr.corebank.audit.domain.trail.EncryptedPayload;
import io.github.egeozdemirr.corebank.audit.domain.trail.EventEnvelope;
import io.github.egeozdemirr.corebank.audit.infrastructure.crypto.CryptoFixtures;
import io.github.egeozdemirr.corebank.audit.infrastructure.crypto.ProtectedColumn;
import io.github.egeozdemirr.corebank.audit.support.TestEvents;
import io.github.egeozdemirr.corebank.audit.support.TestKeys;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

class JsonSubjectReaderTest {

    private static final UUID FIRST = UUID.fromString("5d0c8f1a-0000-4000-8000-000000000001");
    private static final UUID SECOND = UUID.fromString("5d0c8f1a-0000-4000-8000-000000000002");
    private static final UUID THIRD = UUID.fromString("5d0c8f1a-0000-4000-8000-000000000003");

    private final JsonSubjectReader reader = new JsonSubjectReader(
            CryptoFixtures.storedMessages(TestKeys.PAYLOAD_KEYS), JsonMapper.builder().build());

    @Test
    void aTransfer_isAboutItselfAndBothAccounts() {
        RecordSubjects read = reader.subjectsOf(event("TransferPosted", """
                {"transferId":"%s","sourceAccountId":"%s","targetAccountId":"%s","postingId":"%s"}"""
                .formatted(FIRST, SECOND, THIRD, UUID.randomUUID())));

        assertThat(read.incomplete()).isEmpty();
        assertThat(read.subjects()).containsExactlyInAnyOrder(new Subject(SubjectType.TRANSFER, FIRST),
                new Subject(SubjectType.ACCOUNT, SECOND), new Subject(SubjectType.ACCOUNT, THIRD));
    }

    @Test
    void aList_namesEachOfItsIds_andNullNamesNone() {
        RecordSubjects viewed = reader.subjectsOf(event("AmlViewed", """
                {"caseIds":["%s","%s"],"alertIds":[],"customerIds":["%s"]}""".formatted(FIRST, SECOND, THIRD)));
        RecordSubjects refused = reader.subjectsOf(event("AmlPartyNameRefused", """
                {"alertId":null,"caseId":"%s"}""".formatted(FIRST)));

        assertThat(viewed).isEqualTo(RecordSubjects.all(Set.of(new Subject(SubjectType.CASE, FIRST),
                new Subject(SubjectType.CASE, SECOND), new Subject(SubjectType.CUSTOMER, THIRD))));
        assertThat(refused).isEqualTo(RecordSubjects.all(Set.of(new Subject(SubjectType.CASE, FIRST))));
    }

    /** An access review's accountId is a login of Keycloak's, not a bank account. */
    @Test
    void anAccessReviewsAccount_isNoBankAccount() {
        assertThat(reader.subjectsOf(event("AccessReviewChanged", "{\"accountId\":\"%s\"}".formatted(FIRST))))
                .isEqualTo(RecordSubjects.all(Set.of()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"t-1\"", "\"1-1-1-1-1\"", "42", "{}"})
    void whatIsNoId_isReported_andTheOtherSubjectsAreKept(String value) {
        RecordSubjects read = reader.subjectsOf(event("TransferPosted",
                "{\"transferId\":%s,\"sourceAccountId\":\"%s\"}".formatted(value, FIRST)));

        assertThat(read.incomplete()).contains(UnindexedReason.INVALID_ID);
        assertThat(read.subjects()).containsExactly(new Subject(SubjectType.ACCOUNT, FIRST));
    }

    @Test
    void anEventTypeWithoutARule_isReported() {
        assertThat(reader.subjectsOf(event("SomethingNew", "{}")))
                .isEqualTo(RecordSubjects.unknown(UnindexedReason.UNKNOWN_EVENT_TYPE));
    }

    @Test
    void aStoredMessage_givesTheSameSubjectsAsWhenItWasAppended() {
        AuditedEvent event = event("AmlCaseChanged", """
                {"caseId":"%s","accountId":"%s","customerId":null,"alertIds":["%s"]}"""
                .formatted(FIRST, SECOND, THIRD));

        assertThat(reader.subjectsOf(stored(event, TestKeys.PAYLOAD_KEYS))).isEqualTo(reader.subjectsOf(event));
    }

    @Test
    void aMessageWhoseKeyIsGone_orThatIsNoMessage_isUnreadable() {
        AuditedEvent event = event("TransferPosted", "{\"transferId\":\"%s\"}".formatted(FIRST));
        AuditedEvent noMessage = new AuditedEvent(event.envelope(), "not json");

        assertThat(reader.subjectsOf(stored(event, "9:" + TestKeys.newKey())))
                .isEqualTo(RecordSubjects.unknown(UnindexedReason.UNREADABLE));
        assertThat(reader.subjectsOf(noMessage)).isEqualTo(RecordSubjects.unknown(UnindexedReason.UNREADABLE));
    }

    private static AuditedEvent event(String eventType, String payload) {
        EventEnvelope envelope = new EventEnvelope(UUID.randomUUID(), eventType, 1, "topic", TestEvents.OCCURRED_AT,
                TestEvents.CORRELATION_ID, TestEvents.ACTOR);
        return new AuditedEvent(envelope, "{\"payload\":%s}".formatted(payload));
    }

    private static AuditRecord stored(AuditedEvent event, String keys) {
        EncryptedPayload payload = new EncryptedPayload(CryptoFixtures.cipher(keys).encrypt(event.payload(),
                ProtectedColumn.AUDIT_RECORD_PAYLOAD, event.envelope().eventId()));
        return AuditRecord.append(ChainHead.GENESIS, event.envelope(), payload, TestEvents.OCCURRED_AT);
    }
}
