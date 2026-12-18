package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListVersion;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsSource;
import io.github.egeozdemirr.corebank.aml.infrastructure.sanctions.SanctionsListsInForce;
import io.github.egeozdemirr.corebank.aml.support.KafkaContainerConfiguration;
import io.github.egeozdemirr.corebank.aml.support.PostgresContainerConfiguration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * The shipped synthetic lists, loaded while the service starts, against a real database (ADR-0031): each version once,
 * with its entries and names in order, and nothing of them can be changed or removed.
 */
@SpringBootTest
@Import({PostgresContainerConfiguration.class, KafkaContainerConfiguration.class})
class SanctionsListsIT {

    @Autowired
    private SanctionsListsInForce inForce;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void everyListIsRecordedOnce_withItsEntryCountAndLoader() {
        List<Map<String, Object>> versions = jdbc.sql(
                "SELECT source, entry_count, loaded_by FROM sanctions_list_version ORDER BY source").query()
                .listOfRows();

        assertThat(versions).extracting(row -> row.get("source"), row -> row.get("entry_count"))
                .containsExactly(tuple("EU_FSF", 5),
                        tuple("OFAC_SDN", 8),
                        tuple("UN_CONSOLIDATED", 5));
        assertThat(versions).extracting(row -> row.get("loaded_by")).containsOnly("system:sanctions-list-load");
        assertThat(count("sanctions_list_entry")).isEqualTo(18);
    }

    @Test
    void anEntrysNamesAreKeptInTheListsOrder() {
        SanctionsListVersion un = inForce.of(SanctionsSource.UN_CONSOLIDATED);

        assertThat(jdbc.sql("""
                SELECT name FROM sanctions_list_name WHERE version_id = ? AND entry_id = 'QDi.901' ORDER BY position""")
                .param(un.versionId().value()).query(String.class).list())
                .containsExactly("MUSTAFA SAHINKAYALI", "MOUSTAFA SHAHINKAYALI");
    }

    @Test
    void theDatabaseRefusesToChangeOrRemoveALoadedList() {
        List<String> statements = List.of(
                "UPDATE sanctions_list_version SET entry_count = entry_count + 1",
                "DELETE FROM sanctions_list_version",
                "TRUNCATE sanctions_list_version CASCADE",
                "UPDATE sanctions_list_entry SET party_type = 'ENTITY'",
                "DELETE FROM sanctions_list_entry",
                "UPDATE sanctions_list_name SET name = 'someone else'",
                "DELETE FROM sanctions_list_name",
                "TRUNCATE sanctions_list_name");

        for (String statement : statements) {
            assertThatThrownBy(() -> jdbc.sql(statement).update()).as(statement)
                    .isInstanceOf(DataAccessException.class);
        }
        assertThat(count("sanctions_list_version")).isEqualTo(3);
    }

    private long count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Long.class).single();
    }
}
