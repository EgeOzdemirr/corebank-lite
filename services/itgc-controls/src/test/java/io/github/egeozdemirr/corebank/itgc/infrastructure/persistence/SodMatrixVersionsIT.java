package io.github.egeozdemirr.corebank.itgc.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.itgc.application.SodMatrixInForce;
import io.github.egeozdemirr.corebank.itgc.application.SodMatrixVersion;
import io.github.egeozdemirr.corebank.itgc.application.SodMatrixVersions;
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

/** The start registers the matrix in the service's database, which keeps every version as it was registered. */
@SpringBootTest
@Import(PostgresContainerConfiguration.class)
class SodMatrixVersionsIT {

    @Autowired
    private SodMatrixInForce inForce;

    @Autowired
    private SodMatrixVersions versions;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void theStartRegistersTheMatrixInForce() {
        assertThat(versions.find(inForce.matrix().version())).hasValue(new SodMatrixVersion(
                inForce.matrix().version(), inForce.matrix().canonicalText(), inForce.registeredAt()));
    }

    @Test
    void aRegisteredVersionIsNotReplaced() {
        SodMatrixVersion registered = versions.find(inForce.matrix().version()).orElseThrow();

        versions.addIfAbsent(new SodMatrixVersion(registered.version(), "another content", Instant.EPOCH));

        assertThat(versions.find(registered.version())).hasValue(registered);
    }

    @ParameterizedTest
    @ValueSource(strings = {"UPDATE sod_matrix_version SET content = 'changed'", "DELETE FROM sod_matrix_version",
        "TRUNCATE sod_matrix_version"})
    void theDatabaseRefusesToChangeOrRemoveAVersion(String statement) {
        assertThatThrownBy(() -> jdbc.sql(statement).update()).isInstanceOf(DataAccessException.class)
                .hasMessageContaining("append-only");
    }
}
