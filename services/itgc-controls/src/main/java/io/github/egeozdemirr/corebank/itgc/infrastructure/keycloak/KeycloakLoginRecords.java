package io.github.egeozdemirr.corebank.itgc.infrastructure.keycloak;

import io.github.egeozdemirr.corebank.itgc.application.LoginRecords;
import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.infrastructure.source.SourceReader;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

/**
 * Logins from the realm's user events, which it keeps for 90 days (ADR-0012). An empty list can mean that nobody logged
 * in, that recording is off or that the events are gone, as after the development Keycloak is made anew. Two events
 * tell these apart: this service's own login, a moment ago, shows that recording is on, and the oldest event shows
 * since when.
 */
@Component
class KeycloakLoginRecords implements LoginRecords {

    private static final ParameterizedTypeReference<List<UserEvent>> EVENTS = new ParameterizedTypeReference<>() {
    };

    private final SourceReader keycloak;
    private final KeycloakProperties properties;
    private final Clock clock;

    KeycloakLoginRecords(SourceReader keycloak, KeycloakProperties properties, Clock clock) {
        this.keycloak = keycloak;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public Instant observedSince() {
        long justNow = clock.instant().minus(properties.ownLoginWithin()).toEpochMilli();
        if (events("/events?type=CLIENT_LOGIN&client={client}&dateFrom={since}&max=1", properties.ownClient(),
                justNow).isEmpty()) {
            throw notRecorded();
        }
        return events("/events?direction=asc&max=1").stream().findFirst()
                .map(oldest -> Instant.ofEpochMilli(oldest.time())).orElseThrow(KeycloakLoginRecords::notRecorded);
    }

    @Override
    public boolean loggedInSince(String accountId, Instant since) {
        return !events("/events?type=LOGIN&user={id}&dateFrom={since}&max=1", accountId, since.toEpochMilli())
                .isEmpty();
    }

    private List<UserEvent> events(String path, Object... variables) {
        return keycloak.read(EVENTS, path, variables).orElseThrow(KeycloakAccounts::unexpected);
    }

    private static SourceUnavailableException notRecorded() {
        return new SourceUnavailableException(UnavailableReason.NOT_RECORDED);
    }

    /** When it happened; the address the login came from is not even read. */
    record UserEvent(long time) {
    }
}
