package io.github.egeozdemirr.corebank.transfer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.transfer.application.port.TransferReader;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.Transfer;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.transfer.infrastructure.crypto.FieldProtectionException;
import io.github.egeozdemirr.corebank.transfer.infrastructure.crypto.ProtectedColumn;
import io.github.egeozdemirr.corebank.transfer.support.RedisTestContainer;
import io.github.egeozdemirr.corebank.transfer.support.TestTransfers;
import io.lettuce.core.KeyScanCursor;
import io.lettuce.core.ScanArgs;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.sync.RedisCommands;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;

/**
 * What transfer-service stores of a transfer's personal data (ADR-0014): the database row and the outbox hold both
 * IBANs and the beneficiary name only as ciphertext bound to the row, and the idempotency records in Redis hold
 * neither those values nor the user or the client's key.
 */
class PersonalDataAtRestIT extends TransferApiIntegrationTest {

    private static final int SCAN_BATCH = 1000;
    private static final List<String> PERSONAL_DATA = List.of(TestTransfers.SOURCE_IBAN, TestTransfers.TARGET_IBAN,
            TestTransfers.BENEFICIARY_NAME);

    /** The row's text form; bytea columns appear as hex, so plaintext bytes in them would show up below. */
    private static final String ROW_TEXT = "SELECT CAST(row_to_json(transfer) AS TEXT) FROM transfer WHERE id = :id";

    @Autowired
    private TransferReader transferReader;

    @Autowired
    private RedisTestContainer redisContainer;

    @Test
    void transferRow_holdsCiphertextThatDecryptsWithItsRow() {
        UUID transferId = UUID.fromString(transferIdOf(create("100.00")));

        String row = jdbcClient.sql(ROW_TEXT).param("id", transferId).query(String.class).single();
        Map<String, Object> ciphertexts = ciphertextsOf(transferId);

        assertThat(row).doesNotContain(PERSONAL_DATA);
        for (Object ciphertext : ciphertexts.values()) {
            assertThat(new String((byte[]) ciphertext, StandardCharsets.ISO_8859_1))
                    .doesNotContain(PERSONAL_DATA);
        }
        assertThat(cipher.decrypt((byte[]) ciphertexts.get("beneficiary_name_ciphertext"),
                ProtectedColumn.TRANSFER_BENEFICIARY_NAME, transferId)).isEqualTo(TestTransfers.BENEFICIARY_NAME);
        Transfer stored = transferReader.findById(new TransferId(transferId)).orElseThrow();
        assertThat(stored.order().source().iban().value()).isEqualTo(TestTransfers.SOURCE_IBAN);
        assertThat(stored.order().target().iban().value()).isEqualTo(TestTransfers.TARGET_IBAN);
        assertThat(stored.order().beneficiaryName().value()).isEqualTo(TestTransfers.BENEFICIARY_NAME);
    }

    @Test
    void outboxRows_holdNoPersonalData() {
        UUID transferId = UUID.fromString(transferIdOf(create("100.00")));

        List<String> rows = jdbcClient.sql(
                        "SELECT CAST(row_to_json(outbox_event) AS TEXT) FROM outbox_event WHERE aggregate_id = :id")
                .param("id", transferId).query(String.class).list();

        assertThat(rows).hasSize(3).allSatisfy(row -> assertThat(row).doesNotContain(PERSONAL_DATA));
    }

    /** Someone with write access to the table cannot give one transfer another's beneficiary without the key. */
    @Test
    void ciphertextCopiedToAnotherRow_cannotBeRead() {
        UUID original = UUID.fromString(transferIdOf(create("100.00")));
        UUID target = UUID.fromString(transferIdOf(create("200.00")));
        byte[] targetsOwn = (byte[]) ciphertextsOf(target).get("beneficiary_name_ciphertext");
        copyBeneficiaryCiphertext(ciphertextsOf(original).get("beneficiary_name_ciphertext"), target);
        try {
            assertThatThrownBy(() -> transferReader.findById(new TransferId(target)))
                    .isInstanceOf(FieldProtectionException.class)
                    .hasMessageContaining("transfer.beneficiary_name of row " + target)
                    .hasMessageNotContaining(TestTransfers.BENEFICIARY_NAME);
        } finally {
            copyBeneficiaryCiphertext(targetsOwn, target);
        }
    }

    /** Only the state and owner token stay readable for the Lua scripts; the key is an HMAC of user and key. */
    @Test
    void idempotencyRecords_holdNoPersonalDataUserOrClientKey() {
        String idempotencyKey = "key-" + UUID.randomUUID();
        assertThat(create(MAKER, createBody("100.00"), idempotencyKey)).hasStatus(HttpStatus.CREATED);

        try (StatefulRedisConnection<String, String> connection = redisContainer.inspector()) {
            RedisCommands<String, String> redis = connection.sync();
            List<String> keys = allKeys(redis);
            assertThat(keys).isNotEmpty().allSatisfy(key -> {
                assertThat(key).doesNotContain(MAKER, idempotencyKey);
                assertThat(redis.get(key)).doesNotContain(PERSONAL_DATA).doesNotContain(MAKER, idempotencyKey);
            });
        }
    }

    private Map<String, Object> ciphertextsOf(UUID transferId) {
        return jdbcClient.sql("""
                        SELECT source_iban_ciphertext, target_iban_ciphertext, beneficiary_name_ciphertext
                          FROM transfer WHERE id = :id
                        """)
                .param("id", transferId).query().singleRow();
    }

    private void copyBeneficiaryCiphertext(Object ciphertext, UUID transferId) {
        jdbcClient.sql("UPDATE transfer SET beneficiary_name_ciphertext = :ciphertext WHERE id = :id")
                .param("ciphertext", ciphertext).param("id", transferId).update();
    }

    private static List<String> allKeys(RedisCommands<String, String> redis) {
        List<String> keys = new ArrayList<>();
        KeyScanCursor<String> cursor = redis.scan(ScanArgs.Builder.limit(SCAN_BATCH));
        keys.addAll(cursor.getKeys());
        while (!cursor.isFinished()) {
            cursor = redis.scan(cursor, ScanArgs.Builder.limit(SCAN_BATCH));
            keys.addAll(cursor.getKeys());
        }
        return keys;
    }
}
