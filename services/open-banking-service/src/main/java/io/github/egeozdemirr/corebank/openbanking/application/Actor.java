package io.github.egeozdemirr.corebank.openbanking.application;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import java.util.Objects;

/**
 * Who changed a consent, as published in an event's {@code actorUserId} (ADR-0026): the customer's id for the
 * customer's own answers, or a named system actor ({@code system:<job>}, ADR-0008) for work no user requested.
 */
public record Actor(String principal) {

    static final String SYSTEM_PREFIX = "system:";

    public Actor {
        Objects.requireNonNull(principal, "principal");
    }

    public static Actor customer(CustomerId customer) {
        return new Actor(customer.toString());
    }

    public static Actor system(String job) {
        return new Actor(SYSTEM_PREFIX + job);
    }
}
