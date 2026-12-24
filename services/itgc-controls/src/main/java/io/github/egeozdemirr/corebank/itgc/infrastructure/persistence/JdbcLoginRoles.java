package io.github.egeozdemirr.corebank.itgc.infrastructure.persistence;

import io.github.egeozdemirr.corebank.itgc.application.PrivilegedAccountSource;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import io.github.egeozdemirr.corebank.itgc.domain.privileged.AccountSystem;
import io.github.egeozdemirr.corebank.itgc.domain.privileged.PrivilegedAccount;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The database server's login roles, from the catalogue every role may read (ADR-0029): no right beyond the service's
 * own login is needed. All of them count as privileged, the services' too: each opens a database.
 */
@Repository
class JdbcLoginRoles implements PrivilegedAccountSource {

    /** The catalogue's columns and the privilege each stands for. */
    private static final Map<String, String> ATTRIBUTES = Map.of(
            "rolsuper", "SUPERUSER",
            "rolcreaterole", "CREATE_ROLE",
            "rolcreatedb", "CREATE_DATABASE",
            "rolreplication", "REPLICATION",
            "rolbypassrls", "BYPASS_ROW_SECURITY");
    private static final String OWN_DATABASE = "CONNECT_TO_OWN_DATABASE";
    private static final String OTHER_DATABASE = "CONNECT_TO_OTHER_DATABASE";
    private static final String MEMBER_OF = "MEMBER_OF:";

    private final JdbcClient jdbc;

    JdbcLoginRoles(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<PrivilegedAccount> privilegedAccounts() {
        return jdbc.sql("""
                        SELECT r.rolname, r.rolsuper, r.rolcreaterole, r.rolcreatedb, r.rolreplication, r.rolbypassrls,
                               ARRAY(SELECT CAST(d.datname AS TEXT) FROM pg_database d
                                     WHERE d.datallowconn AND NOT d.datistemplate AND d.datdba = r.oid
                                       AND has_database_privilege(r.oid, d.oid, 'CONNECT')
                                     ORDER BY 1) AS own_databases,
                               ARRAY(SELECT CAST(d.datname AS TEXT) FROM pg_database d
                                     WHERE d.datallowconn AND NOT d.datistemplate AND d.datdba <> r.oid
                                       AND has_database_privilege(r.oid, d.oid, 'CONNECT')
                                     ORDER BY 1) AS other_databases,
                               ARRAY(SELECT CAST(g.rolname AS TEXT) FROM pg_auth_members m
                                     JOIN pg_roles g ON g.oid = m.roleid
                                     WHERE m.member = r.oid ORDER BY 1) AS memberships
                        FROM pg_roles r
                        WHERE r.rolcanlogin
                        ORDER BY r.rolname""")
                .query((row, rowNumber) -> account(row))
                .list();
    }

    private static PrivilegedAccount account(ResultSet row) throws SQLException {
        String role = row.getString("rolname");
        List<String> own = texts(row, "own_databases");
        List<String> others = texts(row, "other_databases");
        Set<String> privileges = new HashSet<>();
        for (Map.Entry<String, String> attribute : ATTRIBUTES.entrySet()) {
            if (row.getBoolean(attribute.getKey())) {
                privileges.add(attribute.getValue());
            }
        }
        texts(row, "memberships").forEach(group -> privileges.add(MEMBER_OF + group));
        if (!own.isEmpty()) {
            privileges.add(OWN_DATABASE);
        }
        if (!others.isEmpty()) {
            privileges.add(OTHER_DATABASE);
        }
        return new PrivilegedAccount(AccountSystem.POSTGRESQL, new Subject("postgresql:" + role, role), true,
                privileges, Map.of("ownDatabases", String.join(" ", own), "otherDatabases", String.join(" ", others)));
    }

    private static List<String> texts(ResultSet row, String column) throws SQLException {
        Array array = row.getArray(column);
        return List.of((String[]) array.getArray());
    }
}
