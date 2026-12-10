package io.github.egeozdemirr.corebank.transfer.domain.transfer;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The service that started a transfer on a customer's behalf, named by its client id in the realm (for example
 * {@code open-banking-service}, ADR-0026). The maker is still the customer who authorised the payment; this records
 * which service relayed that authorisation, since transfer-service never saw the customer's own token.
 */
public record InitiatingClient(String clientId) {

    private static final Pattern FORMAT = Pattern.compile("^[a-z][a-z0-9-]{0,63}$");

    public InitiatingClient {
        Objects.requireNonNull(clientId, "clientId");
        if (!FORMAT.matcher(clientId).matches()) {
            throw new IllegalArgumentException("A client id is lower-case letters, digits and hyphens");
        }
    }
}
