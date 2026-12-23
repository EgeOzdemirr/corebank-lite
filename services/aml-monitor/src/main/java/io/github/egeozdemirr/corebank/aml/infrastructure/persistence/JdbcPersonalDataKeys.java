package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Which field keys still protect stored parties, holders, notes and evidence keys (ADR-0030 to ADR-0034). A ciphertext
 * starts with a version byte and the id of the key that made it (libs/crypto's Tink variant), so the database can count
 * rows per key without decrypting anything. An old key that protects no row any more can be destroyed: what it
 * encrypted, in backups too, can then never be read again (crypto-shredding).
 */
@Repository
public class JdbcPersonalDataKeys {

    /** Every value of a row is encrypted at once with the same key; the name stands for the row. */
    private static final String ROWS_BY_KEY = """
            SELECT key_id, count(*) AS row_count
              FROM (SELECT ('x' || encode(substring(beneficiary_name FROM 2 FOR 4), 'hex'))::bit(32)::int AS key_id
                      FROM held_transfer_party
                    UNION ALL
                    SELECT ('x' || encode(substring(beneficiary_name FROM 2 FOR 4), 'hex'))::bit(32)::int
                      FROM aml_alert_party WHERE state = 'KEPT'
                    UNION ALL
                    SELECT ('x' || encode(substring(note FROM 2 FOR 4), 'hex'))::bit(32)::int
                      FROM sanctions_whitelist WHERE note IS NOT NULL
                    UNION ALL
                    SELECT ('x' || encode(substring(holder_name FROM 2 FOR 4), 'hex'))::bit(32)::int
                      FROM screened_party
                    UNION ALL
                    SELECT ('x' || encode(substring(note FROM 2 FOR 4), 'hex'))::bit(32)::int
                      FROM aml_alert_dismissal
                    UNION ALL
                    SELECT ('x' || encode(substring(note FROM 2 FOR 4), 'hex'))::bit(32)::int
                      FROM aml_case_step WHERE note IS NOT NULL
                    UNION ALL
                    SELECT ('x' || encode(substring(encrypted_key FROM 2 FOR 4), 'hex'))::bit(32)::int
                      FROM aml_evidence_key
                    UNION ALL
                    SELECT ('x' || encode(substring(encrypted_key FROM 2 FOR 4), 'hex'))::bit(32)::int
                      FROM aml_evidence_notes_key) protected
             GROUP BY key_id""";

    private final JdbcClient jdbc;

    JdbcPersonalDataKeys(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Rows with personal data, by the id of the key that encrypted them. */
    public Map<Integer, Long> rowsByKey() {
        return jdbc.sql(ROWS_BY_KEY)
                .query((row, number) -> Map.entry(row.getInt("key_id"), row.getLong("row_count")))
                .list().stream()
                .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
    }
}
