package io.github.egeozdemirr.corebank.e2e.support;

import java.util.UUID;

/**
 * A service's login to PostgreSQL in this run: its database, the role that owns it alone, and that role's password
 * (ADR-0029). The variable prefix names the service's settings, as in .env: {@code <prefix>_DB_USERNAME} and
 * {@code <prefix>_DB_PASSWORD}.
 */
public record DatabaseLogin(String variablePrefix, String database, String role, String password) {

    /** A login with a password generated for this run only. */
    static DatabaseLogin generated(String variablePrefix, String database, String role) {
        return new DatabaseLogin(variablePrefix, database, role, UUID.randomUUID().toString());
    }

    String roleVariable() {
        return variablePrefix + "_DB_USERNAME";
    }

    String passwordVariable() {
        return variablePrefix + "_DB_PASSWORD";
    }

    /** The entry of create-databases.sh's SERVICE_DATABASES: database, role variable and password variable. */
    String serviceDatabasesEntry() {
        return String.join(":", database, roleVariable(), passwordVariable());
    }

    @Override
    public String toString() {
        return "DatabaseLogin[" + role + "@" + database + "]";
    }
}
