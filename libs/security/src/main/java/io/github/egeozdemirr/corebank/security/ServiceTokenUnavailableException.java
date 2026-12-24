package io.github.egeozdemirr.corebank.security;

/**
 * No service account token could be had. The message names only the kind of failure: messages of the token client can
 * quote Keycloak's answer.
 */
public class ServiceTokenUnavailableException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String errorType;

    ServiceTokenUnavailableException(String errorType, Throwable cause) {
        super("no service account token: " + errorType, cause);
        this.errorType = errorType;
    }

    /** The kind of failure, safe to log. */
    public String errorType() {
        return errorType;
    }
}
