package io.github.egeozdemirr.corebank.openbanking.support;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.Consent;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentRequest;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentRules;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentScope;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.TppClientId;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Synthetic consents: random identifiers only, as the service stores no personal data. */
public final class TestConsents {

    public static final TppClientId TPP = new TppClientId("synthetic-tpp");
    public static final Duration VALIDITY = Duration.ofDays(30);

    private TestConsents() {
    }

    /** A consent for two accounts and both scopes, received now; instants in microseconds, like PostgreSQL's. */
    public static Consent received(ConsentRules rules, Instant now) {
        return received(rules, now, new CustomerId(UUID.randomUUID()));
    }

    /** As {@link #received(ConsentRules, Instant)}, asked of the given customer. */
    public static Consent received(ConsentRules rules, Instant now, CustomerId customer) {
        Instant receivedAt = now.truncatedTo(ChronoUnit.MICROS);
        ConsentRequest request = ConsentRequest.of(customer, TPP,
                Set.of(ConsentScope.ACCOUNT_INFORMATION, ConsentScope.PAYMENT_INITIATION),
                List.of(new AccountId(UUID.randomUUID()), new AccountId(UUID.randomUUID())),
                receivedAt.plus(VALIDITY));
        return Consent.receive(ConsentId.newId(), request, rules, receivedAt);
    }
}
