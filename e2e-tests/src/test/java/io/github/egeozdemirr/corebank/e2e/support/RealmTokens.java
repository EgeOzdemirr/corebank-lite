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
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Logs synthetic realm users in through the public command-line client (password grant, ADR-0012) and keeps each
 * user's access token until shortly before it expires, since a run lasts longer than one token.
 */
final class RealmTokens {

    private static final String CLIENT_ID = "corebank-cli";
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
        return issued.compute(username, (user, token) -> token == null || token.expiresSoon() ? login(user) : token)
                .value();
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

    private IssuedToken login(String username) {
        String form = Map.of("grant_type", "password", "client_id", CLIENT_ID, "username", username,
                        "password", environment.demoUserPassword()).entrySet().stream()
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
