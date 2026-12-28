package io.github.egeozdemirr.corebank.audit.infrastructure.persistence;

import io.github.egeozdemirr.corebank.audit.application.ReadAuditRecordsService;
import io.github.egeozdemirr.corebank.audit.application.RecordDestroyedKeysService;
import io.github.egeozdemirr.corebank.audit.application.port.DestroyedKeys;
import io.github.egeozdemirr.corebank.audit.domain.subject.KeyUsage;
import io.github.egeozdemirr.corebank.crypto.EncryptionKeyIds;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Reads from the chain itself which payload keys were destroyed, and what a key encrypted. */
@Repository
class JdbcDestroyedKeys implements DestroyedKeys {

    /** Only this service writes records of its own topic: a colon is not allowed in the name of one of Kafka's. */
    private static final String RECORDED = """
            SELECT correlation_id, MIN(sequence_number) AS sequence_number
            FROM audit_record
            WHERE event_type = :eventType AND topic = :topic
            GROUP BY correlation_id
            """;

    /** The first bytes of a ciphertext name its key. */
    private static final String USAGE = """
            SELECT COUNT(*) AS records, MAX(recorded_at) AS newest
            FROM audit_record
            WHERE substring(payload_ciphertext FROM 1 FOR :length) = :prefix
            """;

    private final JdbcClient jdbcClient;

    JdbcDestroyedKeys(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public Map<Integer, Long> recordedDestructions() {
        return jdbcClient.sql(RECORDED)
                .param("eventType", RecordDestroyedKeysService.EVENT_TYPE)
                .param("topic", ReadAuditRecordsService.SOURCE)
                .query((row, number) -> Map.entry(keyIdIn(row.getString("correlation_id")),
                        row.getLong("sequence_number")))
                .list().stream().collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    @Override
    public KeyUsage usageOf(int keyId) {
        byte[] prefix = EncryptionKeyIds.prefixOf(keyId);
        return jdbcClient.sql(USAGE).param("length", prefix.length).param("prefix", prefix)
                .query((row, number) -> new KeyUsage(row.getLong("records"),
                        Optional.ofNullable(row.getObject("newest", OffsetDateTime.class))
                                .map(OffsetDateTime::toInstant)))
                .single();
    }

    private static Integer keyIdIn(String correlationId) {
        return Integer.valueOf(correlationId.substring(RecordDestroyedKeysService.CORRELATION_PREFIX.length()));
    }
}
