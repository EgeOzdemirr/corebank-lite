package io.github.egeozdemirr.corebank.e2e.support;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The public HTTP APIs as a client uses them: account-service, transfer-service and audit-service. Calls to
 * account-service and audit-service carry an access token of the realm user whose role the endpoint needs
 * (ADR-0012); transfer-service still takes the actor header until it validates tokens too.
 */
public final class CorebankClient {

    /** Longer than transfer-service's posting budget (5 s), so an unknown outcome arrives as an answer. */
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);
    private static final String JSON = "application/json";
    private static final String CURRENCY = "TRY";
    private static final String ACTOR_HEADER = "X-Actor-User-Id";
    private static final String CORRELATION_HEADER = "X-Correlation-Id";
    private static final String IDEMPOTENCY_HEADER = "Idempotency-Key";
    private static final String AUTHORIZATION_HEADER = "Authorization";
    private static final String ACCOUNT_ADMINISTRATOR = "accountadmin1";
    private static final String AUDITOR = "auditor1";

    private final CorebankEnvironment environment;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(REQUEST_TIMEOUT).build();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final RealmTokens tokens;

    public CorebankClient(CorebankEnvironment environment) {
        this.environment = environment;
        this.tokens = new RealmTokens(environment, http, jsonMapper);
    }

    /** An HTTP status and the JSON body. */
    public record Response(int status, JsonNode body) {

        public String text(String field) {
            return body.path(field).asString();
        }
    }

    public Response openAccount(String holderName, String tckn, String openingDeposit) {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("customerId", UUID.randomUUID());
        request.put("holderName", holderName);
        request.put("holderTckn", tckn);
        request.put("currency", CURRENCY);
        if (openingDeposit != null) {
            request.put("openingDeposit", openingDeposit);
        }
        return post(CorebankEnvironment.ACCOUNT_SERVICE, "/api/v1/accounts", request,
                bearer(ACCOUNT_ADMINISTRATOR));
    }

    /** The realm user id ({@code sub}) of the account administrator who opens the accounts. */
    public String accountAdministratorId() {
        return tokens.subjectOf(ACCOUNT_ADMINISTRATOR);
    }

    public Response balance(String accountId) {
        return get(CorebankEnvironment.ACCOUNT_SERVICE, "/api/v1/accounts/" + accountId + "/balance",
                bearer(ACCOUNT_ADMINISTRATOR));
    }

    /** As {@link #balance(String)}, but without any token. */
    public Response balanceWithoutToken(String accountId) {
        return get(CorebankEnvironment.ACCOUNT_SERVICE, "/api/v1/accounts/" + accountId + "/balance", Map.of());
    }

    public Response createTransfer(String makerUserId, String sourceAccountId, String targetIban,
                                   String beneficiaryName, String amount) {
        Map<String, Object> request = Map.of("sourceAccountId", sourceAccountId, "targetIban", targetIban,
                "beneficiaryName", beneficiaryName, "amount", Map.of("amount", amount, "currency", CURRENCY),
                "channel", "INTERNET_BANKING");
        return post(CorebankEnvironment.TRANSFER_SERVICE, "/api/v1/transfers", request,
                Map.of(ACTOR_HEADER, makerUserId, IDEMPOTENCY_HEADER, UUID.randomUUID().toString()));
    }

    public Response approveTransfer(String checkerUserId, String transferId) {
        return post(CorebankEnvironment.TRANSFER_SERVICE, "/api/v1/transfers/" + transferId + "/approval", null,
                Map.of(ACTOR_HEADER, checkerUserId, IDEMPOTENCY_HEADER, UUID.randomUUID().toString()));
    }

    public Response transfer(String transferId) {
        return get(CorebankEnvironment.TRANSFER_SERVICE, "/api/v1/transfers/" + transferId, Map.of());
    }

    public Response verifyAuditTrail() {
        return get(CorebankEnvironment.AUDIT_SERVICE, "/audit/verify", bearer(AUDITOR));
    }

    /** Verification asked for by a user without {@code AUDIT_READ}. */
    public Response verifyAuditTrailAsAccountAdministrator() {
        return get(CorebankEnvironment.AUDIT_SERVICE, "/audit/verify", bearer(ACCOUNT_ADMINISTRATOR));
    }

    private Map<String, String> bearer(String username) {
        return Map.of(AUTHORIZATION_HEADER, "Bearer " + tokens.accessToken(username));
    }

    private Response get(String service, String path, Map<String, String> headers) {
        return send(service, path, HttpRequest.Builder::GET, headers);
    }

    private Response post(String service, String path, Object body, Map<String, String> headers) {
        HttpRequest.BodyPublisher publisher = body == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(jsonMapper.writeValueAsString(body));
        return send(service, path, builder -> builder.POST(publisher).header("Content-Type", JSON), headers);
    }

    private Response send(String service, String path, Consumer<HttpRequest.Builder> method,
                          Map<String, String> headers) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(environment.baseUrl(service) + path))
                .header("Accept", JSON)
                .header(CORRELATION_HEADER, "e2e-" + UUID.randomUUID())
                .timeout(REQUEST_TIMEOUT);
        headers.forEach(request::header);
        method.accept(request);
        try {
            HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
            JsonNode body = response.body().isBlank() ? jsonMapper.missingNode() : jsonMapper.readTree(response.body());
            return new Response(response.statusCode(), body);
        } catch (IOException exception) {
            throw new IllegalStateException("Request to " + service + " failed", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while calling " + service, exception);
        }
    }
}
