package io.github.egeozdemirr.corebank.transfer.infrastructure.persistence.migration;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.transfer.infrastructure.crypto.CryptoFixtures;
import io.github.egeozdemirr.corebank.transfer.infrastructure.crypto.FieldCipher;
import io.github.egeozdemirr.corebank.transfer.infrastructure.crypto.ProtectedColumn;
import io.github.egeozdemirr.corebank.transfer.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.transfer.support.TestKeys;
import io.github.egeozdemirr.corebank.transfer.support.TestTransfers;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.json.JsonMapper;

/**
 * A database with personal data written before ADR-0014: migrating it encrypts every row (V7), drops the plaintext
 * columns and rewrites the tables, so not even the table files keep the old values (V8).
 */
@Testcontainers
class EncryptExistingPersonalDataIT {

    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse(PostgresContainerConfiguration.POSTGRES_IMAGE));

    private static final FieldCipher CIPHER = CryptoFixtures.cipher(TestKeys.FIELD_KEYS);
    private static final UUID TRANSFER_ID = UUID.randomUUID();
    private static final UUID EVENT_ID = UUID.randomUUID();
    private static final String SOURCE_IBAN = TestTransfers.SOURCE_IBAN;
    private static final String TARGET_IBAN = TestTransfers.TARGET_IBAN;
    private static final String BENEFICIARY = "Ayşe Yılmaz Kaya";
    private static final String EVENT = "{\"eventId\":\"" + EVENT_ID + "\",\"payload\":{\"beneficiaryName\":\""
            + BENEFICIARY + "\",\"targetIban\":\"" + TARGET_IBAN + "\"}}";

    private static JdbcClient jdbcClient;
    private static Flyway migrated;

    @BeforeAll
    static void migrateADatabaseThatHoldsPlaintext() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(),
                POSTGRES.getPassword());
        jdbcClient = JdbcClient.create(dataSource);
        flyway(dataSource).target("6").load().migrate();
        writePlaintextRows();

        migrated = flyway(dataSource).javaMigrations(new EncryptExistingPersonalData(CIPHER)).load();
        migrated.migrate();
    }

    @Test
    void transfer_isEncryptedAndBoundToItsRow() {
        Map<String, Object> row = jdbcClient.sql("""
                        SELECT source_iban_ciphertext, target_iban_ciphertext, beneficiary_name_ciphertext
                          FROM transfer WHERE id = :id
                        """)
                .param("id", TRANSFER_ID).query().singleRow();

        assertThat(CIPHER.decrypt((byte[]) row.get("source_iban_ciphertext"), ProtectedColumn.TRANSFER_SOURCE_IBAN,
                TRANSFER_ID)).isEqualTo(SOURCE_IBAN);
        assertThat(CIPHER.decrypt((byte[]) row.get("target_iban_ciphertext"), ProtectedColumn.TRANSFER_TARGET_IBAN,
                TRANSFER_ID)).isEqualTo(TARGET_IBAN);
        assertThat(CIPHER.decrypt((byte[]) row.get("beneficiary_name_ciphertext"),
                ProtectedColumn.TRANSFER_BENEFICIARY_NAME, TRANSFER_ID)).isEqualTo(BENEFICIARY);
    }

    @Test
    void outboxEvent_isEncryptedAndDecryptsToTheSameMessage() {
        byte[] ciphertext = jdbcClient.sql("SELECT payload_ciphertext FROM outbox_event WHERE id = :id")
                .param("id", EVENT_ID).query(byte[].class).single();

        JsonMapper json = JsonMapper.builder().build();
        assertThat(json.readTree(CIPHER.decrypt(ciphertext, ProtectedColumn.OUTBOX_EVENT_PAYLOAD, EVENT_ID)))
                .isEqualTo(json.readTree(EVENT));
    }

    @Test
    void plaintextColumns_areGone() {
        assertThat(jdbcClient.sql("""
                        SELECT column_name FROM information_schema.columns
                         WHERE table_name IN ('transfer', 'outbox_event')
                           AND column_name IN ('source_iban', 'target_iban', 'beneficiary_name', 'payload')
                        """)
                .query(String.class).list()).isEmpty();
    }

    /** DROP COLUMN alone, and the row versions V7's updates replaced, would leave the plaintext in the files. */
    @Test
    void tableFiles_noLongerContainThePlaintext() {
        jdbcClient.sql("CHECKPOINT").update();

        for (String value : new String[] {SOURCE_IBAN, TARGET_IBAN, BENEFICIARY}) {
            assertThat(fileContains("transfer", value)).as("transfer holds %s", value).isFalse();
            assertThat(fileContains("outbox_event", value)).as("outbox_event holds %s", value).isFalse();
        }
    }

    @Test
    void history_recordsTheJavaMigrationBetweenTheSqlOnes() {
        List<String> appliedVersions = Arrays.stream(migrated.info().applied())
                .map(applied -> applied.getVersion().getVersion())
                .toList();
        assertThat(appliedVersions).containsSubsequence("6", "7", "8");
        MigrationInfo encryption = Arrays.stream(migrated.info().applied())
                .filter(applied -> "7".equals(applied.getVersion().getVersion()))
                .findFirst().orElseThrow();
        assertThat(encryption.getDescription()).isEqualTo("encrypt existing personal data");
        assertThat(encryption.getType()).hasToString("JDBC");
        assertThat(encryption.getState().isFailed()).isFalse();
    }

    private static FluentConfiguration flyway(DriverManagerDataSource dataSource) {
        return Flyway.configure().dataSource(dataSource).locations("classpath:db/migration");
    }

    private static void writePlaintextRows() {
        jdbcClient.sql("""
                        INSERT INTO transfer (id, source_account_id, source_iban, target_account_id, target_iban,
                                              beneficiary_name, amount, currency, channel, maker_user_id,
                                              approval_required, status, business_day, requested_at, posted_at,
                                              version)
                        VALUES (:id, :source, :sourceIban, :target, :targetIban, :beneficiary, 100.00, 'TRY',
                                'MOBILE', 'maker-1', false, 'POSTED', DATE '2026-12-04', now(), now(), 0)
                        """)
                .param("id", TRANSFER_ID).param("source", UUID.randomUUID()).param("sourceIban", SOURCE_IBAN)
                .param("target", UUID.randomUUID()).param("targetIban", TARGET_IBAN).param("beneficiary", BENEFICIARY)
                .update();
        jdbcClient.sql("""
                        INSERT INTO outbox_event (id, aggregate_type, aggregate_id, event_type, schema_version, topic,
                                                  partition_key, payload, occurred_at)
                        VALUES (:id, 'Transfer', :transfer, 'TransferPosted', 1, 'banking.transfers.posted.v1',
                                :key, CAST(:payload AS JSONB), now())
                        """)
                .param("id", EVENT_ID).param("transfer", TRANSFER_ID).param("key", UUID.randomUUID().toString())
                .param("payload", EVENT)
                .update();
    }

    /** Reads the table's data file itself; the test database user is a superuser. */
    private static boolean fileContains(String table, String value) {
        return Boolean.TRUE.equals(jdbcClient.sql("""
                        SELECT position(convert_to(:value, 'UTF8')
                                        IN pg_read_binary_file(pg_relation_filepath(CAST(:table AS REGCLASS)))) > 0
                        """)
                .param("value", value).param("table", table)
                .query(Boolean.class).single());
    }
}
