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
 * The public HTTP APIs as a client uses them: account-service, transfer-service and audit-service. Every call
 * carries an access token of the realm user whose role the endpoint needs (ADR-0012): accounts are opened by an
 * account administrator for customer1 unless a test asks otherwise, customer1 makes the transfers and checker1
 * approves and reads them.
 */
public final class CorebankClient {

    /** Longer than transfer-service's posting budget (5 s), so an unknown outcome arrives as an answer. */
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);
    private static final String JSON = "application/json";
    private static final String CURRENCY = "TRY";
    private static final String CORRELATION_HEADER = "X-Correlation-Id";
    private static final String IDEMPOTENCY_HEADER = "Idempotency-Key";
    private static final String AUTHORIZATION_HEADER = "Authorization";
    private static final String ACCOUNT_ADMINISTRATOR = "accountadmin1";
    private static final String AUDITOR = "auditor1";
    private static final String CUSTOMER = "customer1";
    private static final String OTHER_CUSTOMER = "customer2";
    private static final String CHECKER = "checker1";

    private final CorebankEnvironment environment;
    /** Sends every request to the gateway instead of the service it is meant for (ADR-0015). */
    private final boolean throughGateway;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(REQUEST_TIMEOUT).build();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final RealmTokens tokens;

    /** Calls each service directly, as the services' own token checks still allow (ADR-0015). */
    public CorebankClient(CorebankEnvironment environment) {
        this(environment, false);
    }

    private CorebankClient(CorebankEnvironment environment, boolean throughGateway) {
        this.environment = environment;
        this.throughGateway = throughGateway;
        this.tokens = new RealmTokens(environment, http, jsonMapper);
    }

    /** A client of the single public entry point: the same calls, all sent to the gateway. */
    public static CorebankClient throughGateway(CorebankEnvironment environment) {
        return new CorebankClient(environment, true);
    }

    /**
     * An HTTP status, the JSON body and the correlation id the request was sent with; the services put it on every
     * event the request causes, which is how a test finds those events in the audit trail.
     */
    public record Response(int status, JsonNode body, String correlationId) {

        public String text(String field) {
            return body.path(field).asString();
        }
    }

    /** An account of customer1, whose login makes the transfers. */
    public Response openAccount(String holderName, String tckn, String openingDeposit) {
        return openAccountOf(CUSTOMER, holderName, tckn, openingDeposit);
    }

    /** An account of customer2, which customer1 may not debit. */
    public Response openAccountOfAnotherCustomer(String holderName, String tckn, String openingDeposit) {
        return openAccountOf(OTHER_CUSTOMER, holderName, tckn, openingDeposit);
    }

    private Response openAccountOf(String customerLogin, String holderName, String tckn, String openingDeposit) {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("customerId", tokens.customerIdOf(customerLogin));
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

    /** The realm user id of customer1, the maker of every transfer. */
    public String makerId() {
        return tokens.subjectOf(CUSTOMER);
    }

    /** The realm user id of checker1, who approves transfers above the threshold. */
    public String checkerId() {
        return tokens.subjectOf(CHECKER);
    }

    public Response balance(String accountId) {
        return get(CorebankEnvironment.ACCOUNT_SERVICE, "/api/v1/accounts/" + accountId + "/balance",
                bearer(ACCOUNT_ADMINISTRATOR));
    }

    /** As {@link #balance(String)}, but without any token. */
    public Response balanceWithoutToken(String accountId) {
        return get(CorebankEnvironment.ACCOUNT_SERVICE, "/api/v1/accounts/" + accountId + "/balance", Map.of());
    }

    /** Made by customer1, who must own the source account. */
    public Response createTransfer(String sourceAccountId, String targetIban, String beneficiaryName, String amount) {
        Map<String, Object> request = Map.of("sourceAccountId", sourceAccountId, "targetIban", targetIban,
                "beneficiaryName", beneficiaryName, "amount", Map.of("amount", amount, "currency", CURRENCY),
                "channel", "INTERNET_BANKING");
        return post(CorebankEnvironment.TRANSFER_SERVICE, "/api/v1/transfers", request,
                withIdempotencyKey(bearer(CUSTOMER)));
    }

    public Response approveTransfer(String transferId) {
        return post(CorebankEnvironment.TRANSFER_SERVICE, "/api/v1/transfers/" + transferId + "/approval", null,
                withIdempotencyKey(bearer(CHECKER)));
    }

    /** Read by customer2, who neither made nor may review it: refused by transfer-service. */
    public Response transferSeenByAnotherCustomer(String transferId) {
        return get(CorebankEnvironment.TRANSFER_SERVICE, "/api/v1/transfers/" + transferId, bearer(OTHER_CUSTOMER));
    }

    /** Read by checker1, who as a reviewer sees every transfer. */
    public Response transfer(String transferId) {
        return get(CorebankEnvironment.TRANSFER_SERVICE, "/api/v1/transfers/" + transferId, bearer(CHECKER));
    }

    public Response verifyAuditTrail() {
        return get(CorebankEnvironment.AUDIT_SERVICE, "/audit/verify", bearer(AUDITOR));
    }

    /** Verification asked for by a user without {@code AUDIT_READ}. */
    public Response verifyAuditTrailAsAccountAdministrator() {
        return get(CorebankEnvironment.AUDIT_SERVICE, "/audit/verify", bearer(ACCOUNT_ADMINISTRATOR));
    }

    private static Map<String, String> withIdempotencyKey(Map<String, String> headers) {
        Map<String, String> withKey = new LinkedHashMap<>(headers);
        withKey.put(IDEMPOTENCY_HEADER, UUID.randomUUID().toString());
        return withKey;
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
        String correlationId = "e2e-" + UUID.randomUUID();
        String baseUrl = environment.baseUrl(throughGateway ? CorebankEnvironment.GATEWAY : service);
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .header("Accept", JSON)
                .header(CORRELATION_HEADER, correlationId)
                .timeout(REQUEST_TIMEOUT);
        headers.forEach(request::header);
        method.accept(request);
        try {
            HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
            JsonNode body = response.body().isBlank() ? jsonMapper.missingNode() : jsonMapper.readTree(response.body());
            return new Response(response.statusCode(), body, correlationId);
        } catch (IOException exception) {
            throw new IllegalStateException("Request to " + service + " failed", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while calling " + service, exception);
        }
    }
}
