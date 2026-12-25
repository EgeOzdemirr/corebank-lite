package io.github.egeozdemirr.corebank.itgc.infrastructure.keycloak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.infrastructure.source.SourceReader;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** What an empty list of events means, with answers in the form the live admin API gives them (26.8). */
class KeycloakLoginRecordsTest {

    private static final Instant NOW = Instant.parse("2026-12-25T06:00:00Z");
    private static final String OWN_LOGIN = "/events?type=CLIENT_LOGIN&client=itgc-controls&dateFrom="
            + NOW.minusSeconds(900).toEpochMilli() + "&max=1";
    private static final String OLDEST = "/events?direction=asc&max=1";

    private final RestClient.Builder builder = RestClient.builder().baseUrl(TestKeycloak.REALM);
    private final MockRestServiceServer keycloak = MockRestServiceServer.bindTo(builder).build();
    private final KeycloakLoginRecords logins = new KeycloakLoginRecords(
            new SourceReader(builder, () -> "the-token"),
            TestKeycloak.properties(1, "itgc-controls"), Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void theOldestEventSaysSinceWhenLoginsAreOnRecord() {
        answer(OWN_LOGIN, "[{\"time\": 1798155593613, \"type\": \"CLIENT_LOGIN\", \"ipAddress\": \"172.17.0.1\"}]");
        answer(OLDEST, "[{\"time\": 1790000000000, \"type\": \"LOGIN\"}]");

        assertThat(logins.observedSince()).isEqualTo(Instant.ofEpochMilli(1790000000000L));
    }

    /** Recording switched off, or everything deleted: Keycloak answers 200 and an empty list to both. */
    @Test
    void withoutItsOwnLogin_nothingIsRecorded() {
        answer(OWN_LOGIN, "[]");

        assertThatThrownBy(logins::observedSince).isInstanceOfSatisfying(SourceUnavailableException.class,
                unavailable -> assertThat(unavailable.reason()).isEqualTo(UnavailableReason.NOT_RECORDED));
    }

    @Test
    void refusedEvents_areNoEvents() {
        keycloak.expect(requestTo(TestKeycloak.REALM + OWN_LOGIN)).andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThatThrownBy(logins::observedSince).isInstanceOfSatisfying(SourceUnavailableException.class,
                unavailable -> assertThat(unavailable.reason()).isEqualTo(UnavailableReason.ACCESS_REFUSED));
    }

    @Test
    void anAccountWasUsedIfOneLoginIsOnRecord() {
        String since = String.valueOf(NOW.toEpochMilli());
        answer("/events?type=LOGIN&user=u1&dateFrom=" + since + "&max=1", "[{\"time\": 1798155593613}]");
        answer("/events?type=LOGIN&user=u2&dateFrom=" + since + "&max=1", "[]");

        assertThat(logins.loggedInSince("u1", NOW)).isTrue();
        assertThat(logins.loggedInSince("u2", NOW)).isFalse();
    }

    private void answer(String path, String json) {
        keycloak.expect(requestTo(TestKeycloak.REALM + path))
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
    }
}
