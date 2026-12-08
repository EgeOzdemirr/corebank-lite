package io.github.egeozdemirr.corebank.account.application;

/**
 * The system as the actor of work no user requested (ADR-0008). The reserved prefix keeps it apart from every user id:
 * a token whose subject starts with it is refused.
 */
public enum SystemActor {

    /** Compares the books every night (ADR-0023). */
    RECONCILIATION("reconciliation");

    /** No user id starts with this; tokens that claim it are refused. */
    public static final String SYSTEM_PREFIX = "system:";

    private final String principal;

    SystemActor(String name) {
        this.principal = SYSTEM_PREFIX + name;
    }

    /** The recorded actor, for example {@code system:reconciliation}. */
    public String principal() {
        return principal;
    }
}
