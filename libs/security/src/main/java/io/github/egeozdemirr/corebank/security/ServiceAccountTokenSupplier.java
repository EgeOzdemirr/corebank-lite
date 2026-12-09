package io.github.egeozdemirr.corebank.security;

import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.grpc.client.interceptor.security.TokenSupplier;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.http.converter.FormHttpMessageConverter;
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.ClientCredentialsOAuth2AuthorizedClientProvider;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.endpoint.RestClientClientCredentialsTokenResponseClient;
import org.springframework.security.oauth2.client.http.OAuth2ErrorResponseErrorHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.security.oauth2.core.http.converter.OAuth2AccessTokenResponseHttpMessageConverter;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * A service's client credentials token for another service's internal API (ADR-0013), sent by a gRPC client's
 * {@code BearerTokenAuthenticationInterceptor}. The token is kept in the authorized
 * client service and requested again only once it expires within {@code refresh-before-expiry}, so Keycloak sees one
 * request per token lifetime, not one per call; Spring gRPC's own {@code ClientCredentialsTokenSupplier} requests a
 * new token for every call. When several calls find the token expiring at the same moment, each may request one; the
 * last answer is kept.
 *
 * <p>If no token can be had, the call is not sent: the failure becomes UNAVAILABLE without the called service's
 * {@code ErrorInfo}, which a caller treats as the called service being unreachable (for transfer-service: a posting's
 * outcome stays unknown and a lookup answers 503, ADR-0004, ADR-0005). The ERROR line names only the exception type:
 * messages of the token client can quote Keycloak's answer.
 */
public final class ServiceAccountTokenSupplier implements TokenSupplier {

    /** The authorized client is stored under this name; there is no user behind a client credentials token. */
    public static final String PRINCIPAL = "service-account";

    private static final Logger LOG = LoggerFactory.getLogger(ServiceAccountTokenSupplier.class);

    private final OAuth2AuthorizedClientManager authorizedClients;
    private final OAuth2AuthorizeRequest request;
    /** The called service, named by the client registration; only used in the failure's log line and status. */
    private final String target;

    ServiceAccountTokenSupplier(OAuth2AuthorizedClientManager authorizedClients, String registrationId) {
        this.authorizedClients = authorizedClients;
        this.request = OAuth2AuthorizeRequest.withClientRegistrationId(registrationId).principal(PRINCIPAL).build();
        this.target = registrationId;
    }

    /** The production wiring, also used by the tests with their own clock and token endpoint. */
    public static ServiceAccountTokenSupplier create(ClientRegistrationRepository registrations,
                                                     OAuth2AuthorizedClientService authorizedClientService,
                                                     ServiceTokenProperties properties, Clock clock) {
        RestClientClientCredentialsTokenResponseClient tokenClient =
                new RestClientClientCredentialsTokenResponseClient();
        tokenClient.setRestClient(tokenRestClient(properties));
        ClientCredentialsOAuth2AuthorizedClientProvider provider =
                new ClientCredentialsOAuth2AuthorizedClientProvider();
        provider.setAccessTokenResponseClient(tokenClient);
        provider.setClockSkew(properties.refreshBeforeExpiry());
        provider.setClock(clock);
        AuthorizedClientServiceOAuth2AuthorizedClientManager manager =
                new AuthorizedClientServiceOAuth2AuthorizedClientManager(registrations, authorizedClientService);
        manager.setAuthorizedClientProvider(provider);
        return new ServiceAccountTokenSupplier(manager, properties.registrationId());
    }

    @Override
    public String token() {
        OAuth2AuthorizedClient client;
        try {
            client = authorizedClients.authorize(request);
        } catch (OAuth2AuthorizationException | RestClientException | IllegalArgumentException failure) {
            // Keycloak refused or did not answer, or the registration is unknown.
            throw unavailable(target, failure.getClass().getSimpleName(), failure);
        }
        if (client == null) {
            throw unavailable(target, "NoAuthorizedClient", null);
        }
        return client.getAccessToken().getTokenValue();
    }

    private static StatusRuntimeException unavailable(String target, String errorType, Throwable cause) {
        LOG.error("Service account token unavailable, {} not called: errorType={}", target, errorType);
        return Status.UNAVAILABLE.withDescription("No service account token for " + target).withCause(cause)
                .asRuntimeException();
    }

    /** As Spring Security's default token client, plus timeouts: by default it would wait for Keycloak forever. */
    private static RestClient tokenRestClient(ServiceTokenProperties properties) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(properties.requestTimeout());
        requestFactory.setReadTimeout(properties.requestTimeout());
        return RestClient.builder()
                .requestFactory(requestFactory)
                .configureMessageConverters(converters -> converters
                        .addCustomConverter(new FormHttpMessageConverter())
                        .addCustomConverter(new OAuth2AccessTokenResponseHttpMessageConverter()))
                .defaultStatusHandler(new OAuth2ErrorResponseErrorHandler())
                .build();
    }
}
