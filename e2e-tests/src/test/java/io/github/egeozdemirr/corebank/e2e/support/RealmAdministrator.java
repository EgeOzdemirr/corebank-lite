package io.github.egeozdemirr.corebank.e2e.support;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Changes the realm as Keycloak's own administrator, for the clients and accounts a test makes and removes again. */
final class RealmAdministrator {

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);
    private static final String JSON = "application/json";
    private static final String FORM = "application/x-www-form-urlencoded";
    private static final int FIRST_ERROR = 400;

    private final CorebankEnvironment environment;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(REQUEST_TIMEOUT).build();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    RealmAdministrator(CorebankEnvironment environment) {
        this.environment = environment;
    }

    /** Gives an account a realm role. */
    void grant(String accountId, String role) {
        administer("POST", "/users/" + accountId + "/role-mappings/realm",
                List.of(administer("GET", "/roles/" + role, null)));
    }

    JsonNode administer(String method, String path, Object body) {
        Map<String, String> administrator = bearer(environment.administratorTokenEndpoint(), Map.of(
                "grant_type", "password", "client_id", "admin-cli",
                "username", environment.keycloakAdministrator(),
                "password", environment.keycloakAdministratorPassword()));
        return send(method, environment.realmAdministrationUrl(path), JSON,
                body == null ? "" : jsonMapper.writeValueAsString(body), administrator);
    }

    /** The Authorization header with the token the endpoint gives for these fields. */
    Map<String, String> bearer(String endpoint, Map<String, String> fields) {
        String form = fields.entrySet().stream()
                .map(field -> field.getKey() + "=" + URLEncoder.encode(field.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
        return Map.of("Authorization",
                "Bearer " + send("POST", endpoint, FORM, form, Map.of()).path("access_token").asString());
    }

    private JsonNode send(String method, String url, String contentType, String body, Map<String, String> headers) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url)).timeout(REQUEST_TIMEOUT)
                .header("Content-Type", contentType).method(method, HttpRequest.BodyPublishers.ofString(body));
        headers.forEach(request::header);
        try {
            HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= FIRST_ERROR) {
                throw new IllegalStateException(method + " " + url + " answered " + response.statusCode());
            }
            return response.body().isBlank() ? jsonMapper.missingNode() : jsonMapper.readTree(response.body());
        } catch (IOException exception) {
            throw new IllegalStateException(method + " " + url + " failed", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while administering the realm", exception);
        }
    }
}
