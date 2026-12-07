package io.github.egeozdemirr.corebank.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.audit.application.RecordAuditEventService;
import io.github.egeozdemirr.corebank.audit.support.KafkaContainerConfiguration;
import io.github.egeozdemirr.corebank.audit.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.audit.support.TestEvents;
import io.github.egeozdemirr.corebank.audit.support.TestTokenConfiguration;
import io.github.egeozdemirr.corebank.audit.support.TestTokens;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The database refuses changes to the audit trail, and a change made behind its back (by a superuser who switches
 * the triggers off) is found by the chain verification endpoint (ADR-0011). Every test undoes its tampering, so the
 * chain is sound again for the next one; the context gets its own database and is closed afterwards.
 */
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext
@Import({PostgresContainerConfiguration.class, KafkaContainerConfiguration.class, TestTokenConfiguration.class})
class AuditChainTamperIT {

    private static final String VERIFY = "/audit/verify";
    private static final int RECORDS_PER_TEST = 4;
    private static final String RECORD_COLUMNS = """
            sequence_number, event_id, event_type, schema_version, topic, occurred_at, correlation_id, actor_user_id,
            hash_format, payload, payload_ciphertext, recorded_at, previous_hash, record_hash""";
    /** Flips the lowest bit of one ciphertext byte; doing it twice restores the record. */
    private static final String FLIP_CIPHERTEXT_BIT = """
            UPDATE audit_record
               SET payload_ciphertext = set_byte(payload_ciphertext, 10, get_byte(payload_ciphertext, 10) # 1)
             WHERE sequence_number = """;

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private RecordAuditEventService recordAuditEventService;

    @BeforeEach
    void recordEventsAndExpectASoundChain() {
        IntStream.range(0, RECORDS_PER_TEST)
                .forEach(index -> recordAuditEventService.record(TestEvents.event(UUID.randomUUID())));
        assertVerification("VALID");
    }

    @Test
    void database_refusesToChangeOrRemoveRecords() {
        assertRefused("UPDATE audit_record SET payload = '{}' WHERE sequence_number = 1", "append-only");
        assertRefused("DELETE FROM audit_record WHERE sequence_number = 1", "append-only");
        assertRefused("TRUNCATE audit_record", "append-only");
    }

    @Test
    void database_letsTheHeadMoveOnlyOneRecordForward() {
        assertRefused("UPDATE audit_chain_head SET last_sequence_number = last_sequence_number - 1", "forward");
        assertRefused("UPDATE audit_chain_head SET last_sequence_number = last_sequence_number + 2", "forward");
        assertRefused("DELETE FROM audit_chain_head", "cannot be removed");
        assertRefused("TRUNCATE audit_chain_head", "cannot be removed");
    }

    /** The hash covers the ciphertext, so verification finds the change without any key (ADR-0014). */
    @Test
    void changedCiphertext_isReportedAsBroken() {
        long target = lastSequenceNumber() - 1;

        bypassingTriggers(FLIP_CIPHERTEXT_BIT + target);
        assertVerification("BROKEN", target, "RECORD_HASH_MISMATCH");

        bypassingTriggers(FLIP_CIPHERTEXT_BIT + target);
        assertVerification("VALID");
    }

    /** Not even with the triggers off can an encrypted record get a plaintext message or lose its ciphertext. */
    @Test
    void database_keepsTheMessageInTheFormTheFormatNames() {
        long target = lastSequenceNumber();

        assertRefusedBypassingTriggers("UPDATE audit_record SET payload = '{}' WHERE sequence_number = " + target);
        assertRefusedBypassingTriggers("UPDATE audit_record SET payload_ciphertext = NULL WHERE sequence_number = "
                + target);
        assertRefusedBypassingTriggers("UPDATE audit_record SET hash_format = 'corebank-audit-chain/v1' "
                + "WHERE sequence_number = " + target);
        assertVerification("VALID");
    }

    @Test
    void removedRecord_isReportedAsASequenceGap() {
        long target = lastSequenceNumber() - 2;
        Map<String, Object> removed = row(target);

        bypassingTriggers("DELETE FROM audit_record WHERE sequence_number = " + target);
        assertVerification("BROKEN", target, "SEQUENCE_GAP");

        reinsert(List.of(removed));
        assertVerification("VALID");
    }

    /** Every remaining link is intact after the tail is cut; only the stored head shows it. */
    @Test
    void removedTail_isReportedAsAHeadMismatch() {
        long last = lastSequenceNumber();
        List<Map<String, Object>> tail = List.of(row(last - 1), row(last));

        bypassingTriggers("DELETE FROM audit_record WHERE sequence_number >= " + (last - 1));
        assertVerification("BROKEN", last - 1, "HEAD_MISMATCH");

        reinsert(tail);
        assertVerification("VALID");
    }

    private void assertVerification(String status) {
        assertThat(verifyChain()).hasStatusOk().bodyJson()
                .extractingPath("$.status").isEqualTo(status);
    }

    private void assertVerification(String status, long firstBrokenSequenceNumber, String reason) {
        assertThat(verifyChain()).hasStatusOk().bodyJson().isLenientlyEqualTo("""
                {"status":"%s","firstBrokenSequenceNumber":%d,"breakReason":"%s"}"""
                .formatted(status, firstBrokenSequenceNumber, reason));
    }

    private void assertRefused(String statement, String reason) {
        assertThatThrownBy(() -> jdbcClient.sql(statement).update())
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining(reason);
    }

    private void assertRefusedBypassingTriggers(String statement) {
        assertThatThrownBy(() -> bypassingTriggers(statement))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("audit_record_payload_matches_format_ck");
    }

    /** What an intruder with superuser rights can do: switch the triggers off for one transaction. */
    private void bypassingTriggers(String statement) {
        transactionTemplate.executeWithoutResult(status -> {
            disableTriggers();
            jdbcClient.sql(statement).update();
        });
    }

    private void disableTriggers() {
        jdbcClient.sql("SET LOCAL session_replication_role = replica").update();
    }

    private long lastSequenceNumber() {
        return jdbcClient.sql("SELECT last_sequence_number FROM audit_chain_head").query(Long.class).single();
    }

    private Map<String, Object> row(long sequenceNumber) {
        return jdbcClient.sql("SELECT " + RECORD_COLUMNS + " FROM audit_record WHERE sequence_number = :number")
                .param("number", sequenceNumber).query().singleRow();
    }

    private void reinsert(List<Map<String, Object>> rows) {
        rows.forEach(row -> jdbcClient.sql("INSERT INTO audit_record (" + RECORD_COLUMNS + ") VALUES ("
                        + ":sequence_number, :event_id, :event_type, :schema_version, :topic, :occurred_at, "
                        + ":correlation_id, :actor_user_id, :hash_format, :payload, :payload_ciphertext, "
                        + ":recorded_at, :previous_hash, :record_hash)")
                .params(row).update());
    }

    private MvcTestResult verifyChain() {
        return mvc.get().uri(VERIFY).header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(TestTokens.auditor()))
                .exchange();
    }
}
