package io.github.egeozdemirr.corebank.security;

import java.time.Clock;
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
 * A service's own client credentials token (ADR-0013), for one client registration. The token is kept in the
 * authorized client service and requested again only once it expires within {@code refresh-before-expiry}, so Keycloak
 * sees one request per token lifetime, not one per call. When several calls find the token expiring at the same
 * moment, each may request one; the last answer is kept.
 */
public final class ServiceAccountToken {

    /** The authorized client is stored under this name; there is no user behind a client credentials token. */
    public static final String PRINCIPAL = "service-account";

    private final OAuth2AuthorizedClientManager authorizedClients;
    private final OAuth2AuthorizeRequest request;

    private ServiceAccountToken(OAuth2AuthorizedClientManager authorizedClients, String registrationId) {
        this.authorizedClients = authorizedClients;
        this.request = OAuth2AuthorizeRequest.withClientRegistrationId(registrationId).principal(PRINCIPAL).build();
    }

    /** The production wiring, also used by the tests with their own clock and token endpoint. */
    public static ServiceAccountToken create(ClientRegistrationRepository registrations,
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
        return new ServiceAccountToken(manager, properties.registrationId());
    }

    /**
     * The token to send.
     *
     * @throws ServiceTokenUnavailableException if Keycloak refused, did not answer, or the registration is unknown
     */
    public String value() {
        OAuth2AuthorizedClient client;
        try {
            client = authorizedClients.authorize(request);
        } catch (OAuth2AuthorizationException | RestClientException | IllegalArgumentException failure) {
            throw new ServiceTokenUnavailableException(failure.getClass().getSimpleName(), failure);
        }
        if (client == null) {
            throw new ServiceTokenUnavailableException("NoAuthorizedClient", null);
        }
        return client.getAccessToken().getTokenValue();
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
