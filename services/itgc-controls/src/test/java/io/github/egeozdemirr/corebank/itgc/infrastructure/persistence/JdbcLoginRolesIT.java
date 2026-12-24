package io.github.egeozdemirr.corebank.itgc.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.itgc.domain.privileged.PrivilegedAccount;
import io.github.egeozdemirr.corebank.itgc.support.PostgresContainerConfiguration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The login roles of a real server, read from its catalogue. */
@SpringBootTest
@Import(PostgresContainerConfiguration.class)
class JdbcLoginRolesIT {

    @Autowired
    private JdbcLoginRoles loginRoles;

    @Autowired
    private JdbcClient jdbc;

    @AfterEach
    void dropRoles() {
        execute("DROP DATABASE IF EXISTS own_database");
        execute("DROP ROLE IF EXISTS plain_login");
        execute("DROP ROLE IF EXISTS reader_login");
        execute("DROP ROLE IF EXISTS no_login");
    }

    @Test
    void showsEveryLoginRoleWithItsAttributesDatabasesAndMemberships() {
        execute("CREATE ROLE no_login CREATEDB");
        execute("CREATE ROLE plain_login LOGIN");
        execute("CREATE ROLE reader_login LOGIN CREATEROLE IN ROLE pg_read_all_data");
        execute("CREATE DATABASE own_database OWNER plain_login");
        execute("REVOKE ALL ON DATABASE own_database FROM PUBLIC");

        List<PrivilegedAccount> accounts = loginRoles.privilegedAccounts();

        assertThat(accounts).extracting(account -> account.subject().name())
                .contains("plain_login", "reader_login").doesNotContain("no_login", "pg_read_all_data");
        assertThat(named(accounts, "plain_login").privileges()).contains("CONNECT_TO_OWN_DATABASE")
                .doesNotContain("SUPERUSER", "CREATE_ROLE", "CREATE_DATABASE", "REPLICATION");
        assertThat(named(accounts, "plain_login").details()).containsEntry("ownDatabases", "own_database");
        assertThat(named(accounts, "reader_login").privileges())
                .contains("CREATE_ROLE", "MEMBER_OF:pg_read_all_data").doesNotContain("CONNECT_TO_OWN_DATABASE");
        assertThat(named(accounts, "reader_login").details().get("otherDatabases")).doesNotContain("own_database");
        // The container's own user, as POSTGRES_ADMIN_USERNAME is one: a superuser reaches every database.
        assertThat(named(accounts, jdbc.sql("SELECT current_user").query(String.class).single()).privileges())
                .contains("SUPERUSER", "CREATE_ROLE", "CREATE_DATABASE", "REPLICATION", "BYPASS_ROW_SECURITY",
                        "CONNECT_TO_OTHER_DATABASE");
    }

    private void execute(String statement) {
        jdbc.sql(statement).update();
    }

    private static PrivilegedAccount named(List<PrivilegedAccount> accounts, String role) {
        return accounts.stream().filter(account -> role.equals(account.subject().name())).findFirst().orElseThrow();
    }
}
