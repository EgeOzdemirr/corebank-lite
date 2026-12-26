package io.github.egeozdemirr.corebank.e2e.support;

import io.github.egeozdemirr.corebank.e2e.support.CorebankClient.Response;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The IT general controls (ADR-0033): their API as people read it, and the systems they test as itgc-controls' own
 * client reaches them, through the gateway and in Keycloak's admin API.
 */
public final class ItgcClient {

    /** What the tests write down as the reason; it must appear in no event. */
    public static final String ACCESS_REASON = "decided by the end-to-end test";

    private static final String SOD_MATRIX = "/api/v1/itgc/sod-matrix";
    private static final String CONTROL_RUNS = "/api/v1/itgc/control-runs";
    public static final String EVIDENCE_PACKS = "/api/v1/itgc/evidence-packs";
    private static final String ACCESS_REVIEWS = "/api/v1/itgc/access-reviews";
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);

    private final CorebankEnvironment environment;
    private final CorebankClient client;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(REQUEST_TIMEOUT).build();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    public ItgcClient(CorebankEnvironment environment) {
        this.environment = environment;
        this.client = new CorebankClient(environment);
    }

    public Response sodMatrixAs(String username) {
        return client.get(CorebankEnvironment.ITGC_CONTROLS, SOD_MATRIX, client.bearer(username));
    }

    /** Every control with its latest run and how regularly it ran, through the gateway. */
    public Response controlsAs(String username) {
        return client.get(CorebankEnvironment.GATEWAY, "/api/v1/itgc/controls", client.bearer(username));
    }

    /** The runs of one control, newest first, through the gateway. */
    public Response controlRunsAs(String username, String controlId) {
        return client.get(CorebankEnvironment.GATEWAY, CONTROL_RUNS + "?control=" + controlId,
                client.bearer(username));
    }

    public Response controlRunAs(String username, String runId) {
        return client.get(CorebankEnvironment.GATEWAY, CONTROL_RUNS + "/" + runId, client.bearer(username));
    }

    /** Every finding with its state, through the gateway. */
    public Response findingsAs(String username) {
        return client.get(CorebankEnvironment.GATEWAY, "/api/v1/itgc/findings", client.bearer(username));
    }

    /** Opens an access review over the accounts as they are now. */
    public Response openAccessReviewAs(String username) {
        return client.post(CorebankEnvironment.GATEWAY, ACCESS_REVIEWS, Map.of(), client.bearer(username));
    }

    public Response accessReviewAs(String username, String reviewId) {
        return client.get(CorebankEnvironment.GATEWAY, ACCESS_REVIEWS + "/" + reviewId, client.bearer(username));
    }

    public Response decideOnAccessAs(String username, String reviewId, String accountId, String verdict) {
        return client.post(CorebankEnvironment.GATEWAY,
                ACCESS_REVIEWS + "/" + reviewId + "/accounts/" + accountId + "/decision",
                Map.of("verdict", verdict, "reason", ACCESS_REASON), client.bearer(username));
    }

    /** Makes the evidence pack of the audit period, through the gateway. */
    public Response makeEvidencePackAs(String username) {
        return client.post(CorebankEnvironment.GATEWAY, EVIDENCE_PACKS, Map.of(), client.bearer(username));
    }

    /** Asks for the key of a pack's encrypted file, for the auditors' reason. */
    public Response evidenceKeyAs(String username, String packId) {
        return client.post(CorebankEnvironment.GATEWAY, EVIDENCE_PACKS + "/" + packId + "/key-reveals",
                Map.of("reasonCode", "AUDIT_SAMPLING"), client.bearer(username));
    }

    /** A path behind the gateway, read with itgc-controls' own token. */
    public Response readAsItgcControls(String path) {
        return client.get(CorebankEnvironment.GATEWAY, path, client.bearerOfItgcControls());
    }

    /** A POST through the gateway with itgc-controls' own token, which every service must refuse. */
    public Response postAsItgcControls(String path, Map<String, Object> body) {
        return client.post(CorebankEnvironment.GATEWAY, path, body, client.bearerOfItgcControls());
    }

    /** A request to Keycloak's admin API for the realm, with itgc-controls' token for that API. */
    public RealmResponse administerAsItgcControls(String method, String path, Object body) {
        return administer(method, path, body, client.realmBearerOfItgcControls());
    }

    /** A read of Keycloak's admin API with the token itgc-controls sends to the services. */
    public RealmResponse readRealmWithTheServicesToken(String path) {
        return administer("GET", path, null, client.bearerOfItgcControls());
    }

    /** A read of Keycloak's admin API for the realm as a synthetic person. */
    public RealmResponse readRealmAs(String username, String path) {
        return administer("GET", path, null, client.bearer(username));
    }

    /** The realm user id of a synthetic person. */
    public String userId(String username) {
        return client.subjectOf(username);
    }

    private RealmResponse administer(String method, String path, Object body, Map<String, String> headers) {
        HttpRequest.BodyPublisher publisher = body == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(jsonMapper.writeValueAsString(body));
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(environment.realmAdministrationUrl(path)))
                .timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/json")
                .method(method, publisher);
        headers.forEach(request::header);
        try {
            HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
            return new RealmResponse(response.statusCode(), response.body().isBlank()
                    ? jsonMapper.missingNode() : jsonMapper.readTree(response.body()));
        } catch (IOException exception) {
            throw new IllegalStateException(method + " " + path + " of the realm failed", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while calling the realm's admin API", exception);
        }
    }

    /** What Keycloak's admin API answered. */
    public record RealmResponse(int status, JsonNode body) {
    }
}
