package io.github.egeozdemirr.corebank.audit.domain.identity;

/** The identity provider's two lists of events. Each is read to its end by itself. */
public enum IdentityEventSource {
    USERS("keycloak:corebank/events"),
    ADMINISTRATION("keycloak:corebank/admin-events");

    private final String recordedAs;

    IdentityEventSource(String recordedAs) {
        this.recordedAs = recordedAs;
    }

    /** In place of a topic, which these records do not come from; no topic can be called this. */
    public String recordedAs() {
        return recordedAs;
    }
}
