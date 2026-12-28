package io.github.egeozdemirr.corebank.e2e.support;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The public HTTP APIs as a client uses them: account-service, transfer-service, audit-service and the open banking
 * API of open-banking-service, reached through the gateway, the single public entry point (ADR-0015). Every call
 * carries an access token of the realm user whose role the endpoint needs (ADR-0012): accounts are opened by an
 * account administrator for customer1 unless a test asks otherwise, customer1 makes the transfers, checker1 approves
 * and reads them, reverser1 requests reversals and checker2 decides them (ADR-0016). The synthetic third party
 * provider demo-tpp asks customer1 for consents and initiates payments, which customer1 answers (ADR-0026).
 *
 * <p>A 429 is returned like any other answer, never retried: outside the rate limit test it is a finding.
 */
public final class CorebankClient {

    /** Longer than transfer-service's posting budget (5 s), so an unknown outcome arrives as an answer. */
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);
    private static final String JSON = "application/json";
    private static final String AUDIT_RECORDS = "/audit/records?reason=AUDIT_SAMPLING";
    private static final String CURRENCY = "TRY";
    private static final String CUSTOMER_CHANNEL = "INTERNET_BANKING";
    private static final String OPEN_BANKING_CHANNEL = "OPEN_BANKING";
    private static final String CORRELATION_HEADER = "X-Correlation-Id";
    private static final String IDEMPOTENCY_HEADER = "Idempotency-Key";
    private static final String TRACE_PARENT_HEADER = "traceparent";
    private static final String TRANSFERS_PATH = "/api/v1/transfers";
    private static final String AUTHORIZATION_HEADER = "Authorization";
    private static final String ACCOUNT_ADMINISTRATOR = "accountadmin1";
    private static final String AUDITOR = "auditor1";
    private static final String CUSTOMER = "customer1";
    private static final String OTHER_CUSTOMER = "customer2";
    private static final String CHECKER = "checker1";
    /** Decides reversals: a checker who neither requested them nor approved the transfers (ADR-0016). */
    private static final String REVERSAL_CHECKER = "checker2";
    private static final String REVERSER = "reverser1";
    private static final int OK = 200;
    /** Why the tests look at AML data that is nobody's assigned case; no answer comes without it (ADR-0038). */
    static final String INVESTIGATING = "reason=INVESTIGATION";
    private static final String AML_CUSTOMERS = "/api/v1/aml/customers/";
    private static final String AML_WHITELIST = "/api/v1/aml/sanctions-whitelist";
    private static final String TRANSFERS = "/api/v1/transfers/";
    private static final String REVERSALS = "/reversals";
    private static final String TRANSFER_LIST = "/api/v1/transfers?size=100";
    private static final String ACCOUNT_LIST = "/api/v1/accounts?size=100";
    /** Why staff look at accounts, transfers and reversals, unless a test says otherwise (ADR-0037). */
    private static final String VIEW_REASON = "INVESTIGATION";
    private static final String RECONCILIATION_RUNS = "/ops/reconciliation-runs";
    /** The staff queue of reversals across all transfers (ADR-0016). */
    private static final String REVERSAL_QUEUE = "/api/v1/reversals?size=100";
    private static final String TPP_CONSENTS = "/api/v1/open-banking/consents";
    private static final String CUSTOMER_CONSENTS = "/api/v1/open-banking/customer/consents";
    private static final String TPP_PAYMENTS = "/api/v1/open-banking/payments";
    private static final String CUSTOMER_PAYMENTS = "/api/v1/open-banking/customer/payments";
    private static final List<String> ACCOUNT_INFORMATION_ONLY = List.of("ACCOUNT_INFORMATION");

    private final CorebankEnvironment environment;
    /** The gateway every request is sent to, or empty to call each service directly. */
    private final Optional<String> entryPoint;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(REQUEST_TIMEOUT).build();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final RealmTokens tokens;

    /** A client of the gateway that runs the application's own rate limits. */
    public CorebankClient(CorebankEnvironment environment) {
        this(environment, Optional.of(CorebankEnvironment.GATEWAY));
    }

    private CorebankClient(CorebankEnvironment environment, Optional<String> entryPoint) {
        this.environment = environment;
        this.entryPoint = entryPoint;
        this.tokens = new RealmTokens(environment, http, jsonMapper);
    }

    /** Bypasses the gateway, to show that each service still checks the token itself (ADR-0015). */
    public static CorebankClient direct(CorebankEnvironment environment) {
        return new CorebankClient(environment, Optional.empty());
    }

    /** The same calls through the second gateway, whose small buckets a test empties in a few requests. */
    public static CorebankClient throughSmallLimitGateway(CorebankEnvironment environment) {
        return new CorebankClient(environment, Optional.of(CorebankEnvironment.GATEWAY_SMALL_LIMITS));
    }

    /**
     * An HTTP status, the JSON body, the correlation id the request was sent with and the Location header, if any.
     * The services put the correlation id on every event the request causes, which is how a test finds those events
     * in the audit trail.
     */
    public record Response(int status, JsonNode body, String correlationId, Optional<String> location) {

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

    /** An empty account of a customer nobody logs in as, so no other test touches that customer. */
    public Response openAccountOfCustomerWithoutLogin(String customerId, String holderName, String tckn) {
        return openAccountOfCustomer(customerId, holderName, tckn, null);
    }

    private Response openAccountOf(String customerLogin, String holderName, String tckn, String openingDeposit) {
        return openAccountOfCustomer(tokens.customerIdOf(customerLogin), holderName, tckn, openingDeposit);
    }

    private Response openAccountOfCustomer(String customerId, String holderName, String tckn, String openingDeposit) {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("customerId", customerId);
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

    /** The realm user id of reverser1, who requests every reversal. */
    public String reverserId() {
        return tokens.subjectOf(REVERSER);
    }

    /** The realm user id of auditor1, who reads the audit trail. */
    public String auditorId() {
        return tokens.subjectOf(AUDITOR);
    }

    /** The realm user id of checker2, who decides the reversals. */
    public String reversalCheckerId() {
        return tokens.subjectOf(REVERSAL_CHECKER);
    }

    /** The newest accounts (up to 100), as accountadmin1 sees them: every account. */
    public Response accounts() {
        return get(CorebankEnvironment.ACCOUNT_SERVICE, ACCOUNT_LIST + "&reason=" + VIEW_REASON,
                bearer(ACCOUNT_ADMINISTRATOR));
    }

    /** The newest accounts (up to 100) customer1 sees: only their own. */
    public Response accountsSeenByCustomer() {
        return get(CorebankEnvironment.ACCOUNT_SERVICE, ACCOUNT_LIST, bearer(CUSTOMER));
    }

    /** Listed by checker1, staff without {@code ACCOUNT_ADMIN} and without a customer: sees none. */
    public Response accountsSeenByChecker() {
        return get(CorebankEnvironment.ACCOUNT_SERVICE, ACCOUNT_LIST, bearer(CHECKER));
    }

    /** As accountadmin1, who may read every account. */
    public Response balance(String accountId) {
        return balance(accountId, VIEW_REASON);
    }

    public Response balance(String accountId, String reason) {
        return get(CorebankEnvironment.ACCOUNT_SERVICE, balancePath(accountId) + "?reason=" + reason,
                bearer(ACCOUNT_ADMINISTRATOR));
    }

    public Response balanceWithoutReason(String accountId) {
        return get(CorebankEnvironment.ACCOUNT_SERVICE, balancePath(accountId), bearer(ACCOUNT_ADMINISTRATOR));
    }

    /** As customer1, who sees the balance of their own accounts only. */
    public Response balanceSeenByCustomer(String accountId) {
        return get(CorebankEnvironment.ACCOUNT_SERVICE, balancePath(accountId), bearer(CUSTOMER));
    }

    /** As {@link #balance(String)}, but without any token. */
    public Response balanceWithoutToken(String accountId) {
        return get(CorebankEnvironment.ACCOUNT_SERVICE, balancePath(accountId), Map.of());
    }

    private static String balancePath(String accountId) {
        return "/api/v1/accounts/" + accountId + "/balance";
    }

    /** Made by customer1, who must own the source account. */
    public Response createTransfer(String sourceAccountId, String targetIban, String beneficiaryName, String amount) {
        return post(CorebankEnvironment.TRANSFER_SERVICE, TRANSFERS_PATH,
                transferRequest(sourceAccountId, targetIban, beneficiaryName, amount),
                withIdempotencyKey(bearer(CUSTOMER)));
    }

    /**
     * As {@link #createTransfer}, inside the caller's trace: the request carries the W3C {@code traceparent} header,
     * which the gateway continues (ADR-0019).
     */
    public Response createTransferInTrace(String sourceAccountId, String targetIban, String beneficiaryName,
                                          String amount, String traceParent) {
        Map<String, String> headers = new LinkedHashMap<>(withIdempotencyKey(bearer(CUSTOMER)));
        headers.put(TRACE_PARENT_HEADER, traceParent);
        return post(CorebankEnvironment.TRANSFER_SERVICE, TRANSFERS_PATH,
                transferRequest(sourceAccountId, targetIban, beneficiaryName, amount), headers);
    }

    /**
     * As {@link #createTransfer}, claiming the OPEN_BANKING channel, which only a payment relayed by
     * open-banking-service may carry (ADR-0026).
     */
    public Response createTransferClaimingOpenBanking(String sourceAccountId, String targetIban,
                                                      String beneficiaryName, String amount) {
        return post(CorebankEnvironment.TRANSFER_SERVICE, TRANSFERS_PATH,
                transferRequest(sourceAccountId, targetIban, beneficiaryName, amount, OPEN_BANKING_CHANNEL),
                withIdempotencyKey(bearer(CUSTOMER)));
    }

    private static Map<String, Object> transferRequest(String sourceAccountId, String targetIban,
                                                       String beneficiaryName, String amount) {
        return transferRequest(sourceAccountId, targetIban, beneficiaryName, amount, CUSTOMER_CHANNEL);
    }

    private static Map<String, Object> transferRequest(String sourceAccountId, String targetIban,
                                                       String beneficiaryName, String amount, String channel) {
        return Map.of("sourceAccountId", sourceAccountId, "targetIban", targetIban,
                "beneficiaryName", beneficiaryName, "amount", Map.of("amount", amount, "currency", CURRENCY),
                "channel", channel);
    }

    public Response approveTransfer(String transferId) {
        return approveTransferAs(CHECKER, transferId);
    }

    /** Asked for by customer1, the transfer's maker, who holds no approval role. */
    public Response approveTransferAsMaker(String transferId) {
        return approveTransferAs(CUSTOMER, transferId);
    }

    private Response approveTransferAs(String username, String transferId) {
        return post(CorebankEnvironment.TRANSFER_SERVICE, TRANSFERS + transferId + "/approval", null,
                withIdempotencyKey(bearer(username)));
    }

    /** Read by customer2, who neither made nor may review it: refused by transfer-service. */
    public Response transferSeenByAnotherCustomer(String transferId) {
        return get(CorebankEnvironment.TRANSFER_SERVICE, TRANSFERS + transferId, bearer(OTHER_CUSTOMER));
    }

    /** Read by checker1, who as a reviewer sees every transfer. */
    public Response transfer(String transferId) {
        return get(CorebankEnvironment.TRANSFER_SERVICE, TRANSFERS + transferId + "?reason=" + VIEW_REASON,
                bearer(CHECKER));
    }

    public Response transferWithoutReason(String transferId) {
        return get(CorebankEnvironment.TRANSFER_SERVICE, TRANSFERS + transferId, bearer(CHECKER));
    }

    /** What waits for approval, as checker1 sees it. */
    public Response approvalQueue() {
        return get(CorebankEnvironment.TRANSFER_SERVICE,
                TRANSFER_LIST + "&status=PENDING_APPROVAL&reason=TRANSACTION_REVIEW", bearer(CHECKER));
    }

    /** Read by customer1, who made it. */
    public Response transferSeenByMaker(String transferId) {
        return get(CorebankEnvironment.TRANSFER_SERVICE, TRANSFERS + transferId, bearer(CUSTOMER));
    }

    /** Requested by reverser1 with a reason code of ADR-0016, such as {@code WRONG_BENEFICIARY}. */
    public Response requestReversal(String transferId, String reasonCode) {
        return requestReversalAs(REVERSER, transferId, reasonCode);
    }

    /** Asked for by customer1, who holds no reversal role. */
    public Response requestReversalAsCustomer(String transferId, String reasonCode) {
        return requestReversalAs(CUSTOMER, transferId, reasonCode);
    }

    private Response requestReversalAs(String username, String transferId, String reasonCode) {
        return post(CorebankEnvironment.TRANSFER_SERVICE, TRANSFERS + transferId + REVERSALS,
                Map.of("reasonCode", reasonCode), withIdempotencyKey(bearer(username)));
    }

    /** Decided by checker2. */
    public Response approveReversal(String transferId, String reversalId) {
        return decideReversal(REVERSAL_CHECKER, transferId, reversalId, "/approval");
    }

    /** Decided by checker2. */
    public Response rejectReversal(String transferId, String reversalId) {
        return decideReversal(REVERSAL_CHECKER, transferId, reversalId, "/rejection");
    }

    /** Asked for by reverser1, who requested the reversal and holds no approval role. */
    public Response approveReversalAsRequester(String transferId, String reversalId) {
        return decideReversal(REVERSER, transferId, reversalId, "/approval");
    }

    /** Asked for by reverser1, who requested the reversal and holds no approval role. */
    public Response rejectReversalAsRequester(String transferId, String reversalId) {
        return decideReversal(REVERSER, transferId, reversalId, "/rejection");
    }

    /** Asked for by checker1, who approved the transfer being reversed. */
    public Response approveReversalAsTransferChecker(String transferId, String reversalId) {
        return decideReversal(CHECKER, transferId, reversalId, "/approval");
    }

    private Response decideReversal(String username, String transferId, String reversalId, String decision) {
        return post(CorebankEnvironment.TRANSFER_SERVICE, reversalPath(transferId, reversalId) + decision, null,
                withIdempotencyKey(bearer(username)));
    }

    /** Read by checker2, a reviewer. */
    public Response reversal(String transferId, String reversalId) {
        return get(CorebankEnvironment.TRANSFER_SERVICE,
                reversalPath(transferId, reversalId) + "?reason=" + VIEW_REASON,
                bearer(REVERSAL_CHECKER));
    }

    /** Read by customer1, whose transfer it reverses but who may not see it (ADR-0016). */
    public Response reversalSeenByCustomer(String transferId, String reversalId) {
        return get(CorebankEnvironment.TRANSFER_SERVICE, reversalPath(transferId, reversalId), bearer(CUSTOMER));
    }

    /** The newest transfers (up to 100) of customer1, the only ones a customer's list holds. */
    public Response transfersOfMaker() {
        return get(CorebankEnvironment.TRANSFER_SERVICE, TRANSFER_LIST, bearer(CUSTOMER));
    }

    /** The newest transfers (up to 100) listed by customer2, who made none of customer1's. */
    public Response transfersOfAnotherCustomer() {
        return get(CorebankEnvironment.TRANSFER_SERVICE, TRANSFER_LIST, bearer(OTHER_CUSTOMER));
    }

    /** The newest reversals (up to 100) in a status, as checker2 reviews them. */
    public Response reversalQueue(String status) {
        return get(CorebankEnvironment.TRANSFER_SERVICE,
                REVERSAL_QUEUE + "&status=" + status + "&reason=" + VIEW_REASON,
                bearer(REVERSAL_CHECKER));
    }

    /** Asked for by customer1, who may see no reversal (ADR-0016). */
    public Response reversalQueueSeenByCustomer() {
        return get(CorebankEnvironment.TRANSFER_SERVICE, REVERSAL_QUEUE, bearer(CUSTOMER));
    }

    /** customer1's customer id, from the {@code customer_id} claim of the login. */
    public String customerId() {
        return tokens.customerIdOf(CUSTOMER);
    }

    /** demo-tpp asks a customer for a consent to read the given accounts until {@code validUntil}. */
    public Response requestConsent(String customerId, List<String> accountIds, String validUntil) {
        return requestConsent(customerId, accountIds, validUntil, ACCOUNT_INFORMATION_ONLY);
    }

    /** As {@link #requestConsent(String, List, String)}, for the given scopes. */
    public Response requestConsent(String customerId, List<String> accountIds, String validUntil,
                                   List<String> scopes) {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("customerId", customerId);
        request.put("scopes", scopes);
        request.put("accountIds", accountIds);
        request.put("validUntil", validUntil);
        return post(CorebankEnvironment.OPEN_BANKING_SERVICE, TPP_CONSENTS, request, thirdParty());
    }

    /** The consent as demo-tpp, which asked for it, reads it. */
    public Response consentSeenByTpp(String consentId) {
        return get(CorebankEnvironment.OPEN_BANKING_SERVICE, TPP_CONSENTS + "/" + consentId, thirdParty());
    }

    /** The consents asked of customer1, newest first. */
    public Response consentsOfCustomer() {
        return get(CorebankEnvironment.OPEN_BANKING_SERVICE, CUSTOMER_CONSENTS, bearer(CUSTOMER));
    }

    /** customer2 reads a consent asked of customer1. */
    public Response consentSeenByAnotherCustomer(String consentId) {
        return get(CorebankEnvironment.OPEN_BANKING_SERVICE, CUSTOMER_CONSENTS + "/" + consentId,
                bearer(OTHER_CUSTOMER));
    }

    public Response authoriseConsent(String consentId) {
        return answerConsent(consentId, "authorisation", CUSTOMER);
    }

    /** customer2 tries to authorise a consent asked of customer1. */
    public Response authoriseConsentAsAnotherCustomer(String consentId) {
        return answerConsent(consentId, "authorisation", OTHER_CUSTOMER);
    }

    public Response rejectConsent(String consentId) {
        return answerConsent(consentId, "rejection", CUSTOMER);
    }

    public Response revokeConsent(String consentId) {
        return answerConsent(consentId, "revocation", CUSTOMER);
    }

    /** The consent's accounts that demo-tpp may still read, with IBAN and currency (ADR-0026). */
    public Response consentedAccounts(String consentId) {
        return get(CorebankEnvironment.OPEN_BANKING_SERVICE, consentedAccountsPath(consentId), thirdParty());
    }

    public Response consentedBalance(String consentId, String accountId) {
        return get(CorebankEnvironment.OPEN_BANKING_SERVICE,
                consentedAccountsPath(consentId) + "/" + accountId + "/balance", thirdParty());
    }

    /** The first page of the account's transactions, newest first. */
    public Response consentedTransactions(String consentId, String accountId) {
        return get(CorebankEnvironment.OPEN_BANKING_SERVICE,
                consentedAccountsPath(consentId) + "/" + accountId + "/transactions?page=0&size=20", thirdParty());
    }

    /**
     * demo-tpp initiates a payment from a consent's account (ADR-0026); the customer comes from the consent. The same
     * {@code idempotencyKey} answers with the payment the first request created.
     */
    public Response requestPayment(String idempotencyKey, String consentId, String debtorAccountId,
                                   String creditorIban, String creditorName, String amount) {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("consentId", consentId);
        request.put("debtorAccountId", debtorAccountId);
        request.put("creditorIban", creditorIban);
        request.put("creditorName", creditorName);
        request.put("amount", Map.of("amount", amount, "currency", CURRENCY));
        Map<String, String> headers = new LinkedHashMap<>(thirdParty());
        headers.put(IDEMPOTENCY_HEADER, idempotencyKey);
        return post(CorebankEnvironment.OPEN_BANKING_SERVICE, TPP_PAYMENTS, request, headers);
    }

    /** The payment as demo-tpp follows it, with its transfer as transfer-service reports it now. */
    public Response paymentSeenByTpp(String paymentId) {
        return get(CorebankEnvironment.OPEN_BANKING_SERVICE, TPP_PAYMENTS + "/" + paymentId, thirdParty());
    }

    /** The payment as customer1 sees it before answering, payee included while it is kept. */
    public Response paymentOfCustomer(String paymentId) {
        return get(CorebankEnvironment.OPEN_BANKING_SERVICE, CUSTOMER_PAYMENTS + "/" + paymentId, bearer(CUSTOMER));
    }

    /** customer2 reads a payment asked of customer1. */
    public Response paymentSeenByAnotherCustomer(String paymentId) {
        return get(CorebankEnvironment.OPEN_BANKING_SERVICE, CUSTOMER_PAYMENTS + "/" + paymentId,
                bearer(OTHER_CUSTOMER));
    }

    /** customer1 authorises; open-banking-service then asks transfer-service for the transfer as customer1. */
    public Response authorisePayment(String paymentId) {
        return post(CorebankEnvironment.OPEN_BANKING_SERVICE, CUSTOMER_PAYMENTS + "/" + paymentId + "/authorisation",
                null, bearer(CUSTOMER));
    }

    public Response rejectPayment(String paymentId) {
        return post(CorebankEnvironment.OPEN_BANKING_SERVICE, CUSTOMER_PAYMENTS + "/" + paymentId + "/rejection",
                null, bearer(CUSTOMER));
    }

    private static String consentedAccountsPath(String consentId) {
        return TPP_CONSENTS + "/" + consentId + "/accounts";
    }

    private Response answerConsent(String consentId, String answer, String customerLogin) {
        return post(CorebankEnvironment.OPEN_BANKING_SERVICE, CUSTOMER_CONSENTS + "/" + consentId + "/" + answer, null,
                bearer(customerLogin));
    }

    private Map<String, String> thirdParty() {
        return Map.of(AUTHORIZATION_HEADER, "Bearer " + tokens.thirdPartyAccessToken());
    }

    private static String reversalPath(String transferId, String reversalId) {
        return TRANSFERS + transferId + REVERSALS + "/" + reversalId;
    }

    /** A customer's risk score and its breakdown (ADR-0028), as the named realm user asks for it. */
    public Response riskScoreAs(String username, String customerId) {
        return get(CorebankEnvironment.AML_MONITOR, AML_CUSTOMERS + customerId + "/risk-score?" + INVESTIGATING,
                bearer(username));
    }

    /** An analyst's proposal that a sanctions alert is a false match (ADR-0031). */
    public Response proposeWhitelistEntryAs(String username, String alertId, String note) {
        return post(CorebankEnvironment.AML_MONITOR, AML_WHITELIST, Map.of("alertId", alertId,
                "reasonCode", "DIFFERENT_BIRTH_DATE", "note", note, "validityDays", 30), bearer(username));
    }

    public Response approveWhitelistEntryAs(String username, String entryId) {
        return post(CorebankEnvironment.AML_MONITOR, AML_WHITELIST + "/" + entryId + "/approval", null,
                bearer(username));
    }

    public Response revealWhitelistNoteAs(String username, String entryId, String reasonCode) {
        return post(CorebankEnvironment.AML_MONITOR, AML_WHITELIST + "/" + entryId + "/note-reveals",
                Map.of("reasonCode", reasonCode), bearer(username));
    }

    /** As {@link #riskScoreAs}, with demo-tpp's token, which names the gateway but not aml-monitor (ADR-0026). */
    public Response riskScoreAsThirdParty(String customerId) {
        return get(CorebankEnvironment.AML_MONITOR, AML_CUSTOMERS + customerId + "/risk-score?" + INVESTIGATING,
                thirdParty());
    }

    public Response verifyAuditTrail() {
        return get(CorebankEnvironment.AUDIT_SERVICE, "/audit/verify", bearer(AUDITOR));
    }

    /** Verification with a token obtained elsewhere, such as the management panel's login (ADR-0020). */
    public Response verifyAuditTrailWith(String accessToken) {
        return get(CorebankEnvironment.AUDIT_SERVICE, "/audit/verify",
                Map.of(AUTHORIZATION_HEADER, "Bearer " + accessToken));
    }

    /** The alert queue with a token obtained elsewhere, as the management panel reads it (ADR-0032). */
    public Response newAlertsWith(String accessToken) {
        return get(CorebankEnvironment.AML_MONITOR, "/api/v1/aml/alerts?status=NEW&" + INVESTIGATING,
                Map.of(AUTHORIZATION_HEADER, "Bearer " + accessToken));
    }

    /** The controls with a token obtained elsewhere, as the management panel reads them (ADR-0033). */
    public Response controlsWith(String accessToken) {
        return get(CorebankEnvironment.GATEWAY, "/api/v1/itgc/controls",
                Map.of(AUTHORIZATION_HEADER, "Bearer " + accessToken));
    }

    /** The audit records of one correlation, newest first, as auditor1 reads them: messages masked (ADR-0021). */
    public Response auditRecordsOf(String correlationId) {
        return get(CorebankEnvironment.AUDIT_SERVICE, AUDIT_RECORDS + "&correlationId=" + correlationId,
                bearer(AUDITOR));
    }

    /** The records of one type that a request left in the audit trail, found by its correlation id. */
    public List<JsonNode> auditRecordsOf(Response answer, String eventType) {
        Response records = auditRecordsOf(answer.correlationId());
        if (records.status() != OK) {
            throw new IllegalStateException("The audit trail answered " + records.status() + ": " + records.body());
        }
        return records.body().path("records").valueStream()
                .filter(record -> eventType.equals(record.path("eventType").asString())).toList();
    }

    /** The latest hundred audit records of one event type, newest first. */
    public Response auditRecordsOfType(String eventType) {
        return get(CorebankEnvironment.AUDIT_SERVICE, AUDIT_RECORDS + "&size=100&eventType=" + eventType,
                bearer(AUDITOR));
    }

    /** The audit records about one thing (ADR-0039), newest first; 503 until the index by subject is built. */
    public Response auditRecordsAbout(String subjectType, String subjectId) {
        return get(CorebankEnvironment.AUDIT_SERVICE, AUDIT_RECORDS + "&size=100&subjectType=" + subjectType
                + "&subjectId=" + subjectId, bearer(AUDITOR));
    }

    /** The latest reads of the audit trail, which are records of it themselves (ADR-0021). */
    public Response readsOfTheAuditTrail() {
        return get(CorebankEnvironment.AUDIT_SERVICE, AUDIT_RECORDS + "&eventType=AuditRecordsRead", bearer(AUDITOR));
    }

    /** The same list asked for by accountadmin1, who lacks {@code AUDIT_READ}. */
    public Response auditRecordsAsAccountAdministrator(String correlationId) {
        return get(CorebankEnvironment.AUDIT_SERVICE, AUDIT_RECORDS + "&correlationId=" + correlationId,
                bearer(ACCOUNT_ADMINISTRATOR));
    }

    /** The latest nightly reconciliation runs (ADR-0023), as auditor1 reads them. */
    public Response reconciliationRuns() {
        return get(CorebankEnvironment.ACCOUNT_SERVICE, RECONCILIATION_RUNS + "?size=100", bearer(AUDITOR));
    }

    /** One run with its differences, as auditor1 reads it. */
    public Response reconciliationRun(String runId) {
        return get(CorebankEnvironment.ACCOUNT_SERVICE, RECONCILIATION_RUNS + "/" + runId, bearer(AUDITOR));
    }

    /** The same list asked for by accountadmin1, who lacks {@code AUDIT_READ}. */
    public Response reconciliationRunsAsAccountAdministrator() {
        return get(CorebankEnvironment.ACCOUNT_SERVICE, RECONCILIATION_RUNS, bearer(ACCOUNT_ADMINISTRATOR));
    }

    /** The same list without any token. */
    public Response reconciliationRunsWithoutToken() {
        return get(CorebankEnvironment.ACCOUNT_SERVICE, RECONCILIATION_RUNS, Map.of());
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

    String subjectOf(String username) {
        return tokens.subjectOf(username);
    }

    Map<String, String> bearer(String username) {
        return Map.of(AUTHORIZATION_HEADER, "Bearer " + tokens.accessToken(username));
    }

    /** What itgc-controls reads the services it tests with: its own client's token (ADR-0033). */
    Map<String, String> bearerOfItgcControls() {
        return Map.of(AUTHORIZATION_HEADER, "Bearer " + tokens.itgcControlsAccessToken());
    }

    /** What itgc-controls reads the realm with: its client's token for Keycloak's admin API. */
    Map<String, String> realmBearerOfItgcControls() {
        return Map.of(AUTHORIZATION_HEADER, "Bearer " + tokens.itgcControlsRealmToken());
    }

    Response get(String service, String path, Map<String, String> headers) {
        return send(service, path, HttpRequest.Builder::GET, headers);
    }

    Response post(String service, String path, Object body, Map<String, String> headers) {
        HttpRequest.BodyPublisher publisher = body == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(jsonMapper.writeValueAsString(body));
        return send(service, path, builder -> builder.POST(publisher).header("Content-Type", JSON), headers);
    }

    private Response send(String service, String path, Consumer<HttpRequest.Builder> method,
                          Map<String, String> headers) {
        String correlationId = "e2e-" + UUID.randomUUID();
        String baseUrl = environment.baseUrl(entryPoint.orElse(service));
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .header("Accept", JSON)
                .header(CORRELATION_HEADER, correlationId)
                .timeout(REQUEST_TIMEOUT);
        headers.forEach(request::header);
        method.accept(request);
        try {
            HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
            JsonNode body = response.body().isBlank() ? jsonMapper.missingNode() : jsonMapper.readTree(response.body());
            return new Response(response.statusCode(), body, correlationId, response.headers().firstValue("Location"));
        } catch (IOException exception) {
            throw new IllegalStateException("Request to " + service + " failed", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while calling " + service, exception);
        }
    }
}
