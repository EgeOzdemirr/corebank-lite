package io.github.egeozdemirr.corebank.itgc.domain.privileged;

/** Where a privileged account lives. */
public enum AccountSystem {
    /** The bank's realm. */
    KEYCLOAK,
    /** The realm that administers Keycloak itself, which the service's client cannot see: declared, never observed. */
    KEYCLOAK_MASTER,
    /** A login role of the database server. */
    POSTGRESQL;

    boolean isObservable() {
        return this != KEYCLOAK_MASTER;
    }
}
