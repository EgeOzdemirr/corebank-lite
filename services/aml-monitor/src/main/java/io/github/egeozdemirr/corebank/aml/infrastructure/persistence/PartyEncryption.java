package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.domain.party.Iban;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyDetails;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyName;
import io.github.egeozdemirr.corebank.aml.domain.party.TransferParties;
import io.github.egeozdemirr.corebank.aml.infrastructure.crypto.ProtectedColumn;
import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import io.github.egeozdemirr.corebank.crypto.KeyedHash;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient.StatementSpec;
import org.springframework.stereotype.Component;

/**
 * Turns a transfer's parties into the encrypted columns of one of the party tables and back (ADR-0030): each value
 * bound to its table, column and transfer id, each IBAN also as its keyed hash. Plaintext exists only inside these
 * methods.
 */
@Component
class PartyEncryption {

    static final Columns HELD = new Columns(ProtectedColumn.HELD_SOURCE_IBAN, ProtectedColumn.HELD_TARGET_IBAN,
            ProtectedColumn.HELD_BENEFICIARY_NAME);
    static final Columns ALERT = new Columns(ProtectedColumn.ALERT_SOURCE_IBAN, ProtectedColumn.ALERT_TARGET_IBAN,
            ProtectedColumn.ALERT_BENEFICIARY_NAME);

    private final FieldCipher cipher;
    private final KeyedHash ibanIndex;

    PartyEncryption(FieldCipher cipher, KeyedHash ibanIndex) {
        this.cipher = cipher;
        this.ibanIndex = ibanIndex;
    }

    /** Binds :sourceIbanHash, :targetIbanHash, :sourceIban, :targetIban and :beneficiaryName. */
    StatementSpec bind(StatementSpec statement, TransferParties parties, Columns columns) {
        UUID row = parties.transferId().value();
        return statement
                .param("sourceIbanHash", ibanIndex.of(parties.sourceIban().value()))
                .param("targetIbanHash", ibanIndex.of(parties.targetIban().value()))
                .param("sourceIban", cipher.encrypt(parties.sourceIban().value(), columns.sourceIban(), row))
                .param("targetIban", cipher.encrypt(parties.targetIban().value(), columns.targetIban(), row))
                .param("beneficiaryName", cipher.encrypt(parties.beneficiaryName().value(),
                        columns.beneficiaryName(), row));
    }

    /** Reads transfer_id, occurred_at and the three encrypted columns of the current row. */
    TransferParties read(ResultSet row, Columns columns) throws SQLException {
        TransferId transfer = new TransferId(row.getObject("transfer_id", UUID.class));
        PartyDetails details = readDetails(row, transfer, columns);
        return new TransferParties(transfer, row.getTimestamp("occurred_at").toInstant(), details.sourceIban(),
                details.targetIban(), details.beneficiaryName());
    }

    /** Reads the three encrypted columns of the current row, which is the transfer's. */
    PartyDetails readDetails(ResultSet row, TransferId transfer, Columns columns) throws SQLException {
        UUID bound = transfer.value();
        return new PartyDetails(
                new Iban(cipher.decrypt(row.getBytes("source_iban"), columns.sourceIban(), bound)),
                new Iban(cipher.decrypt(row.getBytes("target_iban"), columns.targetIban(), bound)),
                new PartyName(cipher.decrypt(row.getBytes("beneficiary_name"), columns.beneficiaryName(), bound)));
    }

    /** The three encrypted columns of one party table. */
    record Columns(ProtectedColumn sourceIban, ProtectedColumn targetIban, ProtectedColumn beneficiaryName) {
    }
}
