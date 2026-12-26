package io.github.egeozdemirr.corebank.e2e.support;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Asks Keycloak for tokens, also ones it refuses, and for what audit-service's client may read there (ADR-0035). */
public final class RealmVisitor {

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);
    private static final String AUDIT_CLIENT = "audit-service";
    private static final String ADMIN_API_SCOPE = "kc-admin-api";

    private final CorebankEnvironment environment;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(REQUEST_TIMEOUT).build();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    public RealmVisitor(CorebankEnvironment environment) {
        this.environment = environment;
    }

    /** The status Keycloak answers a person's login with. */
    public int logIn(String username, String password) {
        return askForToken(Map.of("grant_type", "password", "client_id", "corebank-cli", "username", username,
                "password", password)).statusCode();
    }

    /** The status Keycloak answers a service's login with. */
    public int logInAsClient(String clientId, String secret) {
        return askForToken(clientLogin(clientId, secret)).statusCode();
    }

    /** The token audit-service reads the realm's events with. */
    public String auditServiceRealmToken() {
        Map<String, String> fields = new HashMap<>(
                clientLogin(AUDIT_CLIENT, environment.auditServiceClientSecret()));
        fields.put("scope", ADMIN_API_SCOPE);
        return tokenIn(askForToken(fields));
    }

    /** The token its client gets when it does not ask for the admin API. */
    public String auditServiceOrdinaryToken() {
        return tokenIn(askForToken(clientLogin(AUDIT_CLIENT, environment.auditServiceClientSecret())));
    }

    /** The status of a request to the realm's admin API. */
    public int administer(String method, String path, String token) {
        return send(HttpRequest.newBuilder(URI.create(environment.realmAdministrationUrl(path)))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .method(method, HttpRequest.BodyPublishers.noBody())).statusCode();
    }

    private static Map<String, String> clientLogin(String clientId, String secret) {
        return Map.of("grant_type", "client_credentials", "client_id", clientId, "client_secret", secret);
    }

    private String tokenIn(HttpResponse<String> response) {
        JsonNode token = jsonMapper.readTree(response.body()).path("access_token");
        if (token.isMissingNode()) {
            throw new IllegalStateException("No token: Keycloak answered " + response.statusCode());
        }
        return token.asString();
    }

    private HttpResponse<String> askForToken(Map<String, String> fields) {
        String form = fields.entrySet().stream()
                .map(field -> field.getKey() + "=" + URLEncoder.encode(field.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
        return send(HttpRequest.newBuilder(URI.create(environment.tokenEndpoint()))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form)));
    }

    private HttpResponse<String> send(HttpRequest.Builder request) {
        try {
            return http.send(request.timeout(REQUEST_TIMEOUT).build(), HttpResponse.BodyHandlers.ofString());
        } catch (IOException exception) {
            throw new IllegalStateException("Keycloak did not answer", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while asking Keycloak", exception);
        }
    }
}
