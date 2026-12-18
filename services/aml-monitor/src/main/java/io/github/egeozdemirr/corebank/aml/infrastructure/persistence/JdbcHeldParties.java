package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.application.HeldParties;
import io.github.egeozdemirr.corebank.aml.domain.party.TransferParties;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The held parties (V3__personal_data.sql), encrypted with {@link PartyEncryption}. */
@Repository
class JdbcHeldParties implements HeldParties {

    private static final String HOLD = """
            INSERT INTO held_transfer_party (transfer_id, occurred_at, recorded_at, source_iban_hash, target_iban_hash,
                                             source_iban, target_iban, beneficiary_name)
            VALUES (:transferId, :occurredAt, :recordedAt, :sourceIbanHash, :targetIbanHash, :sourceIban, :targetIban,
                    :beneficiaryName)
            ON CONFLICT (transfer_id) DO NOTHING""";
    private static final String ALERTED_NOT_KEPT = """
            SELECT held.transfer_id, held.occurred_at, held.source_iban, held.target_iban, held.beneficiary_name
              FROM held_transfer_party held
             WHERE EXISTS (SELECT 1 FROM aml_alert_transfer alerted WHERE alerted.transfer_id = held.transfer_id)
               AND NOT EXISTS (SELECT 1 FROM aml_alert_party kept
                                WHERE kept.transfer_id = held.transfer_id AND kept.state <> 'UNAVAILABLE')
             ORDER BY held.recorded_at
             LIMIT :limit""";
    private static final String RELEASE = """
            DELETE FROM held_transfer_party
             WHERE transfer_id IN (SELECT transfer_id FROM held_transfer_party WHERE recorded_at < :cutoff
                                    ORDER BY recorded_at LIMIT :limit FOR UPDATE SKIP LOCKED)""";
    private static final String COUNT_RECORDED_BEFORE =
            "SELECT count(*) FROM held_transfer_party WHERE recorded_at < :cutoff";

    private final JdbcClient jdbc;
    private final PartyEncryption encryption;

    JdbcHeldParties(JdbcClient jdbc, PartyEncryption encryption) {
        this.jdbc = jdbc;
        this.encryption = encryption;
    }

    @Override
    public boolean hold(TransferParties parties, Instant recordedAt) {
        return encryption.bind(jdbc.sql(HOLD), parties, PartyEncryption.HELD)
                .param("transferId", parties.transferId().value())
                .param("occurredAt", Timestamp.from(parties.occurredAt()))
                .param("recordedAt", Timestamp.from(recordedAt))
                .update() > 0;
    }

    @Override
    public List<TransferParties> ofAlertedTransfersNotKept(int limit) {
        return jdbc.sql(ALERTED_NOT_KEPT)
                .param("limit", limit)
                .query((row, number) -> encryption.read(row, PartyEncryption.HELD))
                .list();
    }

    @Override
    public int releaseRecordedBefore(Instant cutoff, int limit) {
        return jdbc.sql(RELEASE).param("cutoff", Timestamp.from(cutoff)).param("limit", limit).update();
    }

    @Override
    public long countRecordedBefore(Instant cutoff) {
        return jdbc.sql(COUNT_RECORDED_BEFORE).param("cutoff", Timestamp.from(cutoff)).query(Long.class).single();
    }
}
