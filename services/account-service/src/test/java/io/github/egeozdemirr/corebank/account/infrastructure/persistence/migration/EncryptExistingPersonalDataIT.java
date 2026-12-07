package io.github.egeozdemirr.corebank.account.infrastructure.persistence.migration;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.account.infrastructure.crypto.BlindIndex;
import io.github.egeozdemirr.corebank.account.infrastructure.crypto.CryptoFixtures;
import io.github.egeozdemirr.corebank.account.infrastructure.crypto.FieldCipher;
import io.github.egeozdemirr.corebank.account.infrastructure.crypto.ProtectedColumn;
import io.github.egeozdemirr.corebank.account.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.account.support.SyntheticData;
import io.github.egeozdemirr.corebank.account.support.TestKeys;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationVersion;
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
 * A database with personal data written before ADR-0014: migrating it encrypts every row (V9), drops the plaintext
 * columns and rewrites the tables, so not even the table files keep the old values (V10).
 */
@Testcontainers
class EncryptExistingPersonalDataIT {

    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse(PostgresContainerConfiguration.POSTGRES_IMAGE));

    private static final FieldCipher CIPHER = CryptoFixtures.cipher(TestKeys.FIELD_KEYS);
    private static final BlindIndex TCKN_INDEX = CryptoFixtures.index(TestKeys.TCKN_INDEX_KEY);
    private static final UUID ACCOUNT_ID = UUID.randomUUID();
    private static final UUID EVENT_ID = UUID.randomUUID();
    private static final UUID TRY_FUNDING = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final String HOLDER_NAME = SyntheticData.fullName();
    private static final String TCKN = SyntheticData.tckn();
    private static final String EVENT = "{\"eventId\":\"" + EVENT_ID + "\",\"payload\":{\"holderName\":\""
            + HOLDER_NAME + "\"}}";
    private static final String SEEDED_FUNDING_NAME = "CoreBank Lite Funding";

    private static JdbcClient jdbcClient;
    private static Flyway migrated;

    @BeforeAll
    static void migrateADatabaseThatHoldsPlaintext() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(),
                POSTGRES.getPassword());
        jdbcClient = JdbcClient.create(dataSource);
        flyway(dataSource).target("8").load().migrate();
        writePlaintextRows();

        migrated = flyway(dataSource).javaMigrations(new EncryptExistingPersonalData(CIPHER, TCKN_INDEX)).load();
        migrated.migrate();
    }

    @Test
    void customerAccount_isEncryptedAndIndexed() {
        Map<String, Object> row = account(ACCOUNT_ID);

        assertThat(CIPHER.decrypt((byte[]) row.get("holder_name_ciphertext"), ProtectedColumn.ACCOUNT_HOLDER_NAME,
                ACCOUNT_ID)).isEqualTo(HOLDER_NAME);
        assertThat(CIPHER.decrypt((byte[]) row.get("holder_tckn_ciphertext"), ProtectedColumn.ACCOUNT_HOLDER_TCKN,
                ACCOUNT_ID)).isEqualTo(TCKN);
        assertThat((byte[]) row.get("holder_tckn_index")).isEqualTo(TCKN_INDEX.of(TCKN));
    }

    @Test
    void seededFundingAccount_isEncryptedWithoutATckn() {
        Map<String, Object> row = account(TRY_FUNDING);

        assertThat(CIPHER.decrypt((byte[]) row.get("holder_name_ciphertext"), ProtectedColumn.ACCOUNT_HOLDER_NAME,
                TRY_FUNDING)).isEqualTo(SEEDED_FUNDING_NAME + " TRY");
        assertThat(row.get("holder_tckn_ciphertext")).isNull();
        assertThat(row.get("holder_tckn_index")).isNull();
    }

    @Test
    void outboxEvent_isEncryptedAndDecryptsToTheSameMessage() {
        byte[] ciphertext = jdbcClient.sql("SELECT payload_ciphertext FROM outbox_event WHERE id = :id")
                .param("id", EVENT_ID).query(byte[].class).single();

        JsonMapper json = JsonMapper.builder().build();
        assertThat(json.readTree(CIPHER.decrypt(ciphertext, ProtectedColumn.OUTBOX_EVENT_PAYLOAD, EVENT_ID)))
                .isEqualTo(json.readTree(EVENT));
    }

    /** DROP COLUMN alone, and the row versions V9's updates replaced, would leave the plaintext in the files. */
    @Test
    void tableFiles_noLongerContainThePlaintext() {
        jdbcClient.sql("CHECKPOINT").update();

        assertThat(fileContains("account", HOLDER_NAME)).isFalse();
        assertThat(fileContains("account", TCKN)).isFalse();
        assertThat(fileContains("account", SEEDED_FUNDING_NAME)).isFalse();
        assertThat(fileContains("outbox_event", HOLDER_NAME)).isFalse();
    }

    @Test
    void history_recordsTheJavaMigrationBetweenTheSqlOnes() {
        assertThat(migrated.info().current().getVersion()).isGreaterThan(MigrationVersion.fromVersion("9"));
        MigrationInfo encryption = Arrays.stream(migrated.info().applied())
                .filter(applied -> "9".equals(applied.getVersion().getVersion()))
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
                        INSERT INTO account (id, iban, account_type, customer_id, holder_name, holder_tckn, currency,
                                             balance, status, opened_at, version)
                        VALUES (:id, 'TR159999900000000000009998', 'CUSTOMER', :customer, :holder, :tckn, 'TRY', 0,
                                'ACTIVE', now(), 0)
                        """)
                .param("id", ACCOUNT_ID).param("customer", UUID.randomUUID())
                .param("holder", HOLDER_NAME).param("tckn", TCKN)
                .update();
        jdbcClient.sql("""
                        INSERT INTO outbox_event (id, aggregate_type, aggregate_id, event_type, schema_version, topic,
                                                  partition_key, payload, occurred_at)
                        VALUES (:id, 'Account', :account, 'AccountOpened', 1, 'banking.accounts.opened.v1',
                                :key, CAST(:payload AS JSONB), now())
                        """)
                .param("id", EVENT_ID).param("account", ACCOUNT_ID).param("key", ACCOUNT_ID.toString())
                .param("payload", EVENT)
                .update();
    }

    private static Map<String, Object> account(UUID id) {
        return jdbcClient.sql("""
                        SELECT holder_name_ciphertext, holder_tckn_ciphertext, holder_tckn_index
                          FROM account WHERE id = :id
                        """)
                .param("id", id).query().singleRow();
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
