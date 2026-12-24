package io.github.egeozdemirr.corebank.e2e.support;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Logs synthetic realm users in through the public command-line client (password grant, ADR-0012), and with their
 * client credentials the synthetic third party provider demo-tpp (ADR-0026) and itgc-controls (ADR-0033). Each access
 * token is kept until shortly before it expires, since a run lasts longer than one token.
 */
final class RealmTokens {

    private static final String CLIENT_ID = "corebank-cli";
    private static final String THIRD_PARTY = "demo-tpp";
    private static final String ITGC_CONTROLS = "itgc-controls";
    private static final String CLIENT_KEY_PREFIX = "client:";
    /** Keycloak's admin API accepts only tokens asked for with this scope, which only itgc-controls may ask for. */
    private static final String ADMIN_API_SCOPE = "kc-admin-api";
    private static final Duration RENEW_BEFORE_EXPIRY = Duration.ofSeconds(30);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);
    private static final int HTTP_OK = 200;

    private final CorebankEnvironment environment;
    private final HttpClient http;
    private final JsonMapper jsonMapper;
    private final Map<String, IssuedToken> issued = new ConcurrentHashMap<>();

    RealmTokens(CorebankEnvironment environment, HttpClient http, JsonMapper jsonMapper) {
        this.environment = environment;
        this.http = http;
        this.jsonMapper = jsonMapper;
    }

    String accessToken(String username) {
        return issued.compute(username, (user, token) -> token == null || token.expiresSoon()
                ? requestToken(user, Map.of("grant_type", "password", "client_id", CLIENT_ID, "username", user,
                        "password", environment.passwordOf(user)))
                : token).value();
    }

    /** demo-tpp's client credentials token: no user, realm role OB_TPP, its client id in {@code azp}. */
    String thirdPartyAccessToken() {
        return clientAccessToken(THIRD_PARTY, environment.demoTppClientSecret(), Map.of());
    }

    /** The token itgc-controls reads the services with, through the gateway (ADR-0033). */
    String itgcControlsAccessToken() {
        return clientAccessToken(ITGC_CONTROLS, environment.itgcControlsClientSecret(), Map.of());
    }

    /** The token itgc-controls reads the realm with, for Keycloak's admin API only (ADR-0033). */
    String itgcControlsRealmToken() {
        return clientAccessToken(ITGC_CONTROLS, environment.itgcControlsClientSecret(),
                Map.of("scope", ADMIN_API_SCOPE));
    }

    /** Keycloak refuses an empty scope, so a request names one only if it needs one. */
    private String clientAccessToken(String clientId, String secret, Map<String, String> scope) {
        Map<String, String> fields = new HashMap<>(scope);
        fields.putAll(Map.of("grant_type", "client_credentials", "client_id", clientId, "client_secret", secret));
        return issued.compute(CLIENT_KEY_PREFIX + clientId + scope, (client, token) ->
                token == null || token.expiresSoon() ? requestToken(clientId, fields) : token).value();
    }

    /** The token's subject: the realm user id the services record as the actor. */
    String subjectOf(String username) {
        return claimOf(username, "sub");
    }

    /** The customer a customer login acts for, from the {@code customer_id} claim. */
    String customerIdOf(String username) {
        return claimOf(username, "customer_id");
    }

    private String claimOf(String username, String claim) {
        String payload = accessToken(username).split("\\.")[1];
        JsonNode claims = jsonMapper.readTree(Base64.getUrlDecoder().decode(payload));
        return claims.path(claim).asString();
    }

    private IssuedToken requestToken(String username, Map<String, String> fields) {
        String form = fields.entrySet().stream()
                .map(field -> field.getKey() + "=" + URLEncoder.encode(field.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
        HttpRequest request = HttpRequest.newBuilder(URI.create(environment.tokenEndpoint()))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .timeout(REQUEST_TIMEOUT)
                .POST(HttpRequest.BodyPublishers.ofString(form))
                .build();
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != HTTP_OK) {
                throw new IllegalStateException("Login of " + username + " failed with " + response.statusCode());
            }
            JsonNode body = jsonMapper.readTree(response.body());
            return new IssuedToken(body.path("access_token").asString(),
                    Instant.now().plusSeconds(body.path("expires_in").asLong()));
        } catch (IOException exception) {
            throw new IllegalStateException("Login of " + username + " failed", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while logging in " + username, exception);
        }
    }

    private record IssuedToken(String value, Instant expiresAt) {

        boolean expiresSoon() {
            return Instant.now().plus(RENEW_BEFORE_EXPIRY).isAfter(expiresAt);
        }
    }
}
