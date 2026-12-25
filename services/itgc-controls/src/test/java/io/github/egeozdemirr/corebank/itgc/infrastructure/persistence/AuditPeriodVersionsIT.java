package io.github.egeozdemirr.corebank.itgc.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.itgc.application.AuditPeriodVersions;
import io.github.egeozdemirr.corebank.itgc.domain.control.AuditPeriod;
import io.github.egeozdemirr.corebank.itgc.support.PostgresContainerConfiguration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The start registers the audit period in the service's database, which keeps every version as it was registered. */
@SpringBootTest
@Import(PostgresContainerConfiguration.class)
class AuditPeriodVersionsIT {

    @Autowired
    private AuditPeriod inForce;

    @Autowired
    private AuditPeriodVersions versions;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void theStartRegistersThePeriodInForce_andNothingReplacesIt() {
        versions.addIfAbsent(new AuditPeriod(inForce.version(), inForce.startsOn().plusDays(1), inForce.zone(),
                "another reason"), Instant.EPOCH);

        assertThat(versions.find(inForce.version())).hasValue(inForce);
    }

    @ParameterizedTest
    @ValueSource(strings = {"UPDATE audit_period_version SET starts_on = '2027-01-01'",
        "DELETE FROM audit_period_version", "TRUNCATE audit_period_version CASCADE"})
    void theDatabaseRefusesToChangeOrRemoveAVersion(String statement) {
        assertThatThrownBy(() -> jdbc.sql(statement).update()).isInstanceOf(DataAccessException.class)
                .hasMessageContaining("append-only");
    }
}
