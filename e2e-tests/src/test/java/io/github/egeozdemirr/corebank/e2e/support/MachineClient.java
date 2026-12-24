package io.github.egeozdemirr.corebank.e2e.support;

import io.github.egeozdemirr.corebank.e2e.support.CorebankClient.Response;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A client the realm file does not have: a service account that an administrator gave a person's role and the audience
 * of the service it calls, as by mistake. It exists only while a test runs and is deleted when the test closes it.
 */
public final class MachineClient implements AutoCloseable {

    private final RealmAdministrator realm;
    private final CorebankClient client;
    private final String clientId = "e2e-machine-" + UUID.randomUUID();
    private final String secret = UUID.randomUUID().toString();
    private final String clientPath;
    private final Map<String, String> token;

    private MachineClient(CorebankEnvironment environment, String role, String audience) {
        this.realm = new RealmAdministrator(environment);
        this.client = new CorebankClient(environment);
        realm.administer("POST", "/clients", Map.of("clientId", clientId, "secret", secret, "publicClient", false,
                "standardFlowEnabled", false, "serviceAccountsEnabled", true, "fullScopeAllowed", true,
                "protocolMappers", List.of(audienceMapper("gateway"), audienceMapper(audience))));
        this.clientPath = "/clients/" + realm.administer("GET", "/clients?clientId=" + clientId, null)
                .path(0).path("id").asString();
        String account = realm.administer("GET", clientPath + "/service-account-user", null).path("id").asString();
        realm.grant(account, role);
        this.token = realm.bearer(environment.tokenEndpoint(), Map.of("grant_type", "client_credentials",
                "client_id", clientId, "client_secret", secret));
    }

    public static MachineClient holding(CorebankEnvironment environment, String role, String audience) {
        return new MachineClient(environment, role, audience);
    }

    /** The login of its service account, which Keycloak leaves out of its list of users. */
    public String login() {
        return "service-account-" + clientId;
    }

    public Response get(String path) {
        return client.get(CorebankEnvironment.GATEWAY, path, token);
    }

    public Response post(String path, Map<String, Object> body) {
        return client.post(CorebankEnvironment.GATEWAY, path, body, token);
    }

    @Override
    public void close() {
        realm.administer("DELETE", clientPath, null);
    }

    private static Map<String, Object> audienceMapper(String audience) {
        return Map.of("name", "audience " + audience, "protocol", "openid-connect",
                "protocolMapper", "oidc-audience-mapper",
                "config", Map.of("included.custom.audience", audience, "access.token.claim", "true"));
    }
}
