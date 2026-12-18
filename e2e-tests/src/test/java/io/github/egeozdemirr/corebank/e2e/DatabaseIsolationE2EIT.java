package io.github.egeozdemirr.corebank.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.e2e.support.CorebankEnvironment;
import io.github.egeozdemirr.corebank.e2e.support.DatabaseLogin;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Each service logs in to PostgreSQL with a role of its own, which owns its database and nothing else, and may connect
 * to no other database (ADR-0029): neither another service's nor PostgreSQL's own. infra/postgres/create-databases.sh
 * set them up, as docker compose and kind do.
 */
class DatabaseIsolationE2EIT {

    /** PostgreSQL's SQLSTATE for a missing privilege: here, CONNECT on a database. */
    private static final String INSUFFICIENT_PRIVILEGE = "42501";

    private static final CorebankEnvironment ENVIRONMENT = CorebankEnvironment.get();

    static Stream<DatabaseLogin> logins() {
        return ENVIRONMENT.databaseLogins().stream();
    }

    /** Every role with every database that is not its own. */
    static Stream<Arguments> loginsWithOtherDatabases() {
        List<DatabaseLogin> logins = ENVIRONMENT.databaseLogins();
        return logins.stream().flatMap(login -> Stream.concat(
                        logins.stream().map(DatabaseLogin::database),
                        Stream.of(CorebankEnvironment.maintenanceDatabase()))
                .filter(database -> !database.equals(login.database()))
                .map(database -> Arguments.of(login, database)));
    }

    @ParameterizedTest
    @MethodSource("logins")
    void eachServicesRole_ownsItsDatabase_andConnectsToIt(DatabaseLogin login) throws SQLException {
        try (Connection connection = connect(login, login.database());
             Statement statement = connection.createStatement();
             ResultSet owner = statement.executeQuery("""
                     SELECT current_user, pg_get_userbyid(datdba), rolsuper
                     FROM pg_database, pg_roles WHERE datname = current_database() AND rolname = current_user""")) {
            assertThat(owner.next()).isTrue();
            assertThat(owner.getString(1)).isEqualTo(login.role());
            assertThat(owner.getString(2)).isEqualTo(login.role());
            assertThat(owner.getBoolean(3)).as("superuser").isFalse();
        }
    }

    @ParameterizedTest
    @MethodSource("loginsWithOtherDatabases")
    void aServicesRole_cannotConnectToAnotherDatabase(DatabaseLogin login, String otherDatabase) {
        assertThatThrownBy(() -> connect(login, otherDatabase).close())
                .isInstanceOfSatisfying(SQLException.class, refusal -> assertThat(refusal.getSQLState())
                        .as(refusal.getMessage()).isEqualTo(INSUFFICIENT_PRIVILEGE));
    }

    private static Connection connect(DatabaseLogin login, String database) throws SQLException {
        return DriverManager.getConnection(ENVIRONMENT.jdbcUrlOnHost(database), login.role(), login.password());
    }
}
