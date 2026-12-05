package io.github.egeozdemirr.corebank.transfer.infrastructure.grpc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.transfer.support.FakeTokenEndpoint;
import io.github.egeozdemirr.corebank.transfer.support.MutableClock;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.security.oauth2.client.InMemoryOAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;

/**
 * The service account token (ADR-0013) with the production wiring against a fake token endpoint: one request per
 * token lifetime, a new token shortly before expiry, and a failure that stops the call instead of sending it.
 */
@ExtendWith(OutputCaptureExtension.class)
class ServiceAccountTokenSupplierTest {

    private static final String REGISTRATION = "account-service";
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(1);
    private static final Duration REFRESH_BEFORE_EXPIRY = Duration.ofSeconds(60);
    private static final Duration LIFETIME = Duration.ofMinutes(5);
    /** Room for the time between reading the test clock and the token's issue time, both taken from the system. */
    private static final Duration MARGIN = Duration.ofSeconds(10);
    private static final int CALLS = 5;

    private final FakeTokenEndpoint endpoint = FakeTokenEndpoint.start();
    private final Instant start = Instant.now();
    private final MutableClock clock = new MutableClock(start);
    private final ServiceAccountTokenSupplier tokens = supplierFor(endpoint.tokenUri());

    @AfterEach
    void stopEndpoint() {
        endpoint.close();
    }

    @Test
    void consecutiveCalls_shareOneTokenFromOneRequest() {
        List<String> sent = IntStream.range(0, CALLS).mapToObj(call -> tokens.token()).toList();

        assertThat(sent).containsOnly(endpoint.lastIssuedToken());

        assertThat(endpoint.requestCount()).isOne();
        assertThat(endpoint.requestAuthorizations()).containsExactly("Basic " + Base64.getEncoder().encodeToString(
                (FakeTokenEndpoint.CLIENT_ID + ":" + FakeTokenEndpoint.CLIENT_SECRET)
                        .getBytes(StandardCharsets.UTF_8)));
    }

    /** A 5-minute token is kept for 4 minutes, then replaced before it can run out during a call. */
    @Test
    void tokenExpiringWithinTheRefreshWindow_isReplacedBeforeItRunsOut() {
        String first = tokens.token();

        clock.setInstant(start.plus(LIFETIME).minus(REFRESH_BEFORE_EXPIRY).minus(MARGIN));
        assertThat(tokens.token()).isEqualTo(first);
        assertThat(endpoint.requestCount()).isOne();

        clock.setInstant(start.plus(LIFETIME).minus(REFRESH_BEFORE_EXPIRY).plus(MARGIN));
        assertThat(tokens.token()).isNotEqualTo(first).isEqualTo(endpoint.lastIssuedToken());
        assertThat(endpoint.requestCount()).isEqualTo(2);
    }

    /** Keycloak answers with an error: no token, no call, one ERROR line without the answer's text. */
    @Test
    void tokenEndpointUnavailable_stopsTheCallAsUnavailable(CapturedOutput output) {
        endpoint.switchOff();

        assertUnavailable();
        assertThat(output).contains("Service account token unavailable, account-service not called")
                .doesNotContain("temporarily_unavailable")
                .doesNotContain(FakeTokenEndpoint.CLIENT_SECRET);
    }

    /** A failure is not remembered: the next call asks again and gets a token once Keycloak is back. */
    @Test
    void tokenEndpointBackAfterAnOutage_issuesATokenAgain() {
        endpoint.switchOff();
        assertUnavailable();

        endpoint.switchOn();

        assertThat(tokens.token()).isEqualTo(endpoint.lastIssuedToken());
        assertThat(endpoint.requestCount()).isEqualTo(2);
    }

    @Test
    void tokenEndpointNotListening_stopsTheCallAsUnavailable() {
        String closedEndpoint = endpoint.tokenUri();
        endpoint.close();

        assertThatThrownBy(() -> supplierFor(closedEndpoint).token())
                .isInstanceOfSatisfying(StatusRuntimeException.class, failure ->
                        assertThat(failure.getStatus().getCode()).isEqualTo(Status.Code.UNAVAILABLE));
    }

    /** A Keycloak that accepts the connection but never answers costs one request timeout, not a hung request. */
    @Test
    void tokenEndpointThatNeverAnswers_failsAfterTheRequestTimeout() throws IOException {
        try (ServerSocket silent = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            ServiceAccountTokenSupplier silentTokens = supplierFor(
                    "http://localhost:" + silent.getLocalPort() + "/token");
            Instant before = Instant.now();

            assertThatThrownBy(silentTokens::token).isInstanceOfSatisfying(StatusRuntimeException.class,
                    failure -> assertThat(failure.getStatus().getCode()).isEqualTo(Status.Code.UNAVAILABLE));
            assertThat(Duration.between(before, Instant.now())).isLessThan(REQUEST_TIMEOUT.multipliedBy(3));
        }
    }

    private void assertUnavailable() {
        assertThatThrownBy(tokens::token).isInstanceOfSatisfying(StatusRuntimeException.class, failure ->
                assertThat(failure.getStatus().getCode()).isEqualTo(Status.Code.UNAVAILABLE));
    }

    private ServiceAccountTokenSupplier supplierFor(String tokenUri) {
        InMemoryClientRegistrationRepository registrations = new InMemoryClientRegistrationRepository(
                ClientRegistration.withRegistrationId(REGISTRATION)
                        .clientId(FakeTokenEndpoint.CLIENT_ID)
                        .clientSecret(FakeTokenEndpoint.CLIENT_SECRET)
                        .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                        .tokenUri(tokenUri)
                        .build());
        return ServiceAccountTokenSupplier.create(registrations,
                new InMemoryOAuth2AuthorizedClientService(registrations),
                new ServiceTokenProperties(REGISTRATION, REQUEST_TIMEOUT, REFRESH_BEFORE_EXPIRY), clock);
    }
}
