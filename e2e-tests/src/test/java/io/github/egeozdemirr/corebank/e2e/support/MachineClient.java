package io.github.egeozdemirr.corebank.e2e.support;

import io.github.egeozdemirr.corebank.e2e.support.CorebankClient.Response;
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
import java.util.UUID;
import java.util.stream.Collectors;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A client the realm file does not have: a service account that an administrator gave a person's role and the audience
 * of the service it calls, as by mistake. It exists only while a test runs and is deleted when the test closes it.
 */
public final class MachineClient implements AutoCloseable {

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);
    private static final String JSON = "application/json";
    private static final String FORM = "application/x-www-form-urlencoded";
    private static final int FIRST_ERROR = 400;

    private final CorebankEnvironment environment;
    private final CorebankClient client;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(REQUEST_TIMEOUT).build();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final String clientId = "e2e-machine-" + UUID.randomUUID();
    private final String secret = UUID.randomUUID().toString();
    private final String clientPath;
    private final Map<String, String> token;

    private MachineClient(CorebankEnvironment environment, String role, String audience) {
        this.environment = environment;
        this.client = new CorebankClient(environment);
        administer("POST", "/clients", Map.of("clientId", clientId, "secret", secret, "publicClient", false,
                "standardFlowEnabled", false, "serviceAccountsEnabled", true, "fullScopeAllowed", true,
                "protocolMappers", List.of(audienceMapper("gateway"), audienceMapper(audience))));
        this.clientPath = "/clients/" + administer("GET", "/clients?clientId=" + clientId, null)
                .path(0).path("id").asString();
        String account = administer("GET", clientPath + "/service-account-user", null).path("id").asString();
        administer("POST", "/users/" + account + "/role-mappings/realm",
                List.of(administer("GET", "/roles/" + role, null)));
        this.token = bearer(environment.tokenEndpoint(), Map.of("grant_type", "client_credentials",
                "client_id", clientId, "client_secret", secret));
    }

    public static MachineClient holding(CorebankEnvironment environment, String role, String audience) {
        return new MachineClient(environment, role, audience);
    }

    public Response get(String path) {
        return client.get(CorebankEnvironment.GATEWAY, path, token);
    }

    public Response post(String path, Map<String, Object> body) {
        return client.post(CorebankEnvironment.GATEWAY, path, body, token);
    }

    @Override
    public void close() {
        administer("DELETE", clientPath, null);
    }

    private static Map<String, Object> audienceMapper(String audience) {
        return Map.of("name", "audience " + audience, "protocol", "openid-connect",
                "protocolMapper", "oidc-audience-mapper",
                "config", Map.of("included.custom.audience", audience, "access.token.claim", "true"));
    }

    private JsonNode administer(String method, String path, Object body) {
        Map<String, String> administrator = bearer(environment.administratorTokenEndpoint(), Map.of(
                "grant_type", "password", "client_id", "admin-cli",
                "username", environment.keycloakAdministrator(),
                "password", environment.keycloakAdministratorPassword()));
        return send(method, environment.realmAdministrationUrl(path), JSON,
                body == null ? "" : jsonMapper.writeValueAsString(body), administrator);
    }

    private Map<String, String> bearer(String endpoint, Map<String, String> fields) {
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
