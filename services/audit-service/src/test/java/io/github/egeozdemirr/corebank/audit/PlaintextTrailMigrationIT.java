package io.github.egeozdemirr.corebank.audit;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.audit.application.RecordAuditEventService;
import io.github.egeozdemirr.corebank.audit.application.VerifyAuditChainService;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecordHasher;
import io.github.egeozdemirr.corebank.audit.domain.trail.ChainHash;
import io.github.egeozdemirr.corebank.audit.domain.trail.ChainHead;
import io.github.egeozdemirr.corebank.audit.domain.trail.EventEnvelope;
import io.github.egeozdemirr.corebank.audit.domain.trail.PlaintextPayload;
import io.github.egeozdemirr.corebank.audit.domain.verification.ChainVerification;
import io.github.egeozdemirr.corebank.audit.support.KafkaContainerConfiguration;
import io.github.egeozdemirr.corebank.audit.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.audit.support.TestEvents;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;

/**
 * A trail written before payload encryption (schema V1, format v1) is migrated: its records keep their plaintext and
 * their format, because the trail is append-only, and the chain goes on with encrypted v2 records and stays valid
 * (ADR-0014). The context starts at V1, so the old records are written the way the service wrote them then.
 */
@SpringBootTest(properties = "spring.flyway.target=1")
@DirtiesContext
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Import({PostgresContainerConfiguration.class, KafkaContainerConfiguration.class})
class PlaintextTrailMigrationIT {

    private static final int PLAINTEXT_RECORDS = 2;
    private static final int ENCRYPTED_RECORDS = 3;
    private static final Instant RECORDED_AT = Instant.parse("2026-12-04T10:00:00.000001Z");

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private RecordAuditEventService recordAuditEventService;

    @Autowired
    private VerifyAuditChainService verifyAuditChainService;

    private final List<UUID> plaintextEvents = new ArrayList<>();
    private final List<UUID> encryptedEvents = new ArrayList<>();

    @BeforeAll
    void writeAPlaintextTrailThenMigrateAndGoOn() {
        ChainHead head = ChainHead.GENESIS;
        for (int index = 0; index < PLAINTEXT_RECORDS; index++) {
            head = appendPlaintextRecord(head);
        }

        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();

        for (int index = 0; index < ENCRYPTED_RECORDS; index++) {
            UUID eventId = UUID.randomUUID();
            recordAuditEventService.record(TestEvents.event(eventId));
            encryptedEvents.add(eventId);
        }
    }

    @Test
    void oldRecords_keepTheirPlaintextAndFormat() {
        plaintextEvents.forEach(eventId -> assertThat(row(eventId))
                .containsEntry("hash_format", "corebank-audit-chain/v1")
                .containsEntry("payload", TestEvents.event(eventId).payload())
                .containsEntry("payload_ciphertext", null));
    }

    @Test
    void newRecords_areEncrypted() {
        encryptedEvents.forEach(eventId -> assertThat(row(eventId))
                .containsEntry("hash_format", "corebank-audit-chain/v2")
                .containsEntry("payload", null)
                .doesNotContainEntry("payload_ciphertext", null));
    }

    @Test
    void chainOfBothFormats_isValid() {
        ChainVerification verification = verifyAuditChainService.verify();

        assertThat(verification.isValid()).as(verification.toString()).isTrue();
        assertThat(verification.verifiedRecords()).isEqualTo(PLAINTEXT_RECORDS + ENCRYPTED_RECORDS);
    }

    /** As the service wrote a record before V2: every column of V1, hash format v1 over the plaintext message. */
    private ChainHead appendPlaintextRecord(ChainHead head) {
        UUID eventId = UUID.randomUUID();
        EventEnvelope envelope = TestEvents.envelope(eventId);
        PlaintextPayload message = new PlaintextPayload(TestEvents.event(eventId).payload());
        long sequenceNumber = head.nextSequenceNumber();
        ChainHash hash = AuditRecordHasher.hash(sequenceNumber, envelope, message, RECORDED_AT, head.hash());
        jdbcClient.sql("""
                        INSERT INTO audit_record (sequence_number, event_id, event_type, schema_version, topic,
                                                  occurred_at, correlation_id, actor_user_id, payload, recorded_at,
                                                  previous_hash, record_hash)
                        VALUES (:sequenceNumber, :eventId, :eventType, :schemaVersion, :topic, :occurredAt,
                                :correlationId, :actorUserId, :payload, :recordedAt, :previousHash, :recordHash)
                        """)
                .param("sequenceNumber", sequenceNumber).param("eventId", eventId)
                .param("eventType", envelope.eventType()).param("schemaVersion", envelope.schemaVersion())
                .param("topic", envelope.topic()).param("occurredAt", utc(envelope.occurredAt()))
                .param("correlationId", envelope.correlationId()).param("actorUserId", envelope.actorUserId())
                .param("payload", message.text()).param("recordedAt", utc(RECORDED_AT))
                .param("previousHash", head.hash().hex()).param("recordHash", hash.hex())
                .update();
        jdbcClient.sql("UPDATE audit_chain_head SET last_sequence_number = :number, last_hash = :hash, "
                        + "updated_at = now()")
                .param("number", sequenceNumber).param("hash", hash.hex()).update();
        jdbcClient.sql("INSERT INTO processed_events (event_id, processed_at) VALUES (:eventId, now())")
                .param("eventId", eventId).update();
        plaintextEvents.add(eventId);
        return new ChainHead(sequenceNumber, hash);
    }

    private Map<String, Object> row(UUID eventId) {
        return jdbcClient.sql("SELECT hash_format, payload, payload_ciphertext FROM audit_record "
                + "WHERE event_id = :eventId").param("eventId", eventId).query().singleRow();
    }

    private static OffsetDateTime utc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
