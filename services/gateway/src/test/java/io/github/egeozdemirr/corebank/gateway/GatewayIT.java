package io.github.egeozdemirr.corebank.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.gateway.infrastructure.ratelimit.TokenBucketLimiter;
import io.github.egeozdemirr.corebank.gateway.support.FakeServices;
import io.github.egeozdemirr.corebank.gateway.support.FakeServices.ReceivedRequest;
import io.github.egeozdemirr.corebank.gateway.support.FakeServicesConfiguration;
import io.github.egeozdemirr.corebank.gateway.support.RedisContainerConfiguration;
import io.github.egeozdemirr.corebank.gateway.support.RedisTestContainer;
import io.github.egeozdemirr.corebank.gateway.support.TestTokenConfiguration;
import io.github.egeozdemirr.corebank.gateway.support.TestTokens;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.netty.http.client.HttpClient;

/**
 * The gateway as it runs (ADR-0015): real routes, real token validation, real Redis with the ACL user of
 * docker-compose.yml, and fake services behind it. The test properties make the buckets small: standard 3 requests,
 * transfer writes 2, both refilling one per second. Every test uses users of its own, so no test sees another's
 * bucket.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
@Import({TestTokenConfiguration.class, RedisContainerConfiguration.class, FakeServicesConfiguration.class})
class GatewayIT {

    private static final int STANDARD_BURST = 3;
    private static final int TRANSFER_WRITE_BURST = 2;
    /** Requests a bucket may gain when a test's requests cross one second of Redis's clock. */
    private static final int ONE_SECOND_BOUNDARY_REFILL = 1;
    private static final String CORRELATION_ID = "X-Correlation-Id";
    private static final String ACTOR = "X-Actor-User-Id";
    private static final String TRANSFER_BODY = "{\"amount\":\"10.00\"}";

    @Autowired
    private WebTestClient client;

    @Autowired
    private FakeServices services;

    @Autowired
    private RedisTestContainer redis;

    /** The client the routes use, as Spring Cloud Gateway built it with every customizer applied. */
    @Autowired
    private HttpClient routesClient;

    @BeforeEach
    void forgetEarlierRequests() {
        services.clear();
    }

    @Test
    void routesClient_keepsAServiceAddressAtMostTheConfiguredTime() {
        // application.yml's default: a recreated service container is reached at its new address within seconds.
        assertThat(routesClient.configuration().getNameResolverProvider().cacheMaxTimeToLive())
                .isEqualTo(Duration.ofSeconds(5));
    }

    @Test
    void routesEachPathToItsService() {
        String token = TestTokens.validFor(newUser());

        assertServedBy(get("/api/v1/accounts/42", token), FakeServices.ACCOUNT_SERVICE, "/api/v1/accounts/42");
        assertServedBy(get("/api/v1/transfers/7", token), FakeServices.TRANSFER_SERVICE, "/api/v1/transfers/7");
        assertServedBy(get("/audit/verification", token), FakeServices.AUDIT_SERVICE, "/audit/verification");
    }

    /** The consent API of open banking (ADR-0026), for third parties and customers, under the standard limit. */
    @Test
    void routesTheConsentApiToTheOpenBankingService() {
        String token = TestTokens.validFor(newUser());

        assertServedBy(get("/api/v1/open-banking/customer/consents", token), FakeServices.OPEN_BANKING_SERVICE,
                "/api/v1/open-banking/customer/consents");
        assertServedBy(get("/api/v1/open-banking/consents/7", token), FakeServices.OPEN_BANKING_SERVICE,
                "/api/v1/open-banking/consents/7");
    }

    /** The AML API of transaction monitoring (ADR-0028), under the standard limit; aml-monitor checks the roles. */
    @Test
    void routesTheAmlApiToAmlMonitor() {
        String token = TestTokens.validFor(newUser());
        String riskScore = "/api/v1/aml/customers/c1000000-0000-4000-8000-000000000001/risk-score";

        assertServedBy(get(riskScore, token), FakeServices.AML_MONITOR, riskScore);
    }

    /** The ITGC API (ADR-0033), under the standard limit; itgc-controls checks the roles. */
    @Test
    void routesTheItgcApiToItgcControls() {
        String matrix = "/api/v1/itgc/sod-matrix";

        assertServedBy(get(matrix, TestTokens.validFor(newUser())), FakeServices.ITGC_CONTROLS, matrix);
    }

    @Test
    void routesCollectionPathsAndTransferWrites() {
        String user = newUser();

        assertServedBy(get("/api/v1/accounts", TestTokens.validFor(user)), FakeServices.ACCOUNT_SERVICE,
                "/api/v1/accounts");
        assertServedBy(postTransfer("/api/v1/transfers", user), FakeServices.TRANSFER_SERVICE, "/api/v1/transfers");
        assertThat(services.lastReceived().method()).isEqualTo("POST");
        assertThat(services.lastReceived().body()).isEqualTo(TRANSFER_BODY);
    }

    @Test
    void routesTheListsWithTheirQueryUnchanged() {
        String token = TestTokens.validFor(newUser());

        assertServedBy(get("/api/v1/reversals?status=PENDING_APPROVAL&page=1&size=50", token),
                FakeServices.TRANSFER_SERVICE, "/api/v1/reversals");
        assertThat(services.lastReceived().query()).isEqualTo("status=PENDING_APPROVAL&page=1&size=50");
        assertServedBy(get("/api/v1/transfers?status=POSTED", token), FakeServices.TRANSFER_SERVICE,
                "/api/v1/transfers");
        assertThat(services.lastReceived().query()).isEqualTo("status=POSTED");
    }

    @Test
    void reversalQueueRoute_coversOnlyTheQueueItself() {
        get("/api/v1/reversals/7", TestTokens.validFor(newUser())).expectStatus().isForbidden();

        assertThat(services.received()).isEmpty();
    }

    /** The nightly reconciliation's runs (ADR-0023) are account-service's; the service checks AUDIT_READ itself. */
    @Test
    void routesTheReconciliationRunsToTheAccountService() {
        String token = TestTokens.validFor(newUser());
        String runId = "6f1c2a40-8d1e-4f55-9a7e-0c2b3d4e5f60";

        assertServedBy(get("/ops/reconciliation-runs?page=2&size=10", token), FakeServices.ACCOUNT_SERVICE,
                "/ops/reconciliation-runs");
        assertThat(services.lastReceived().query()).isEqualTo("page=2&size=10");
        assertServedBy(get("/ops/reconciliation-runs/" + runId, token), FakeServices.ACCOUNT_SERVICE,
                "/ops/reconciliation-runs/" + runId);
    }

    @Test
    void otherOperationsPaths_areNotRouted() {
        String token = TestTokens.validFor(newUser());

        get("/ops", token).expectStatus().isForbidden();
        get("/ops/reconciliation", token).expectStatus().isForbidden();
        get("/ops/jobs", token).expectStatus().isForbidden();

        assertThat(services.received()).isEmpty();
    }

    /** Each service validates the token again (ADR-0015), so the gateway passes it on unchanged. */
    @Test
    void passesTheAccessTokenOnUnchanged() {
        String token = TestTokens.validFor(newUser());

        get("/api/v1/accounts/1", token);

        assertThat(services.lastReceived().header(HttpHeaders.AUTHORIZATION)).isEqualTo(TestTokens.bearer(token));
    }

    /** The acting user is the token's subject; a header claiming another user is dropped. */
    @Test
    void removesTheActorHeader() {
        client.get().uri("/api/v1/accounts/1")
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(TestTokens.validFor(newUser())))
                .header(ACTOR, "someone-else")
                .exchange()
                .expectStatus().isOk();

        assertThat(services.lastReceived().header(ACTOR)).isNull();
    }

    @Test
    void keepsASafeCorrelationIdAndReturnsIt() {
        client.get().uri("/api/v1/accounts/1")
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(TestTokens.validFor(newUser())))
                .header(CORRELATION_ID, "client-chosen-id.1")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(CORRELATION_ID, "client-chosen-id.1");

        assertThat(services.lastReceived().header(CORRELATION_ID)).isEqualTo("client-chosen-id.1");
    }

    /** An id that could forge log lines or event fields is replaced, for the service and the caller alike. */
    @Test
    void replacesAnUnsafeCorrelationId() {
        String returned = client.get().uri("/api/v1/accounts/1")
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(TestTokens.validFor(newUser())))
                .header(CORRELATION_ID, "bad id\" injected=1")
                .exchange()
                .expectStatus().isOk()
                .returnResult(String.class).getResponseHeaders().getFirst(CORRELATION_ID);

        assertThat(UUID.fromString(returned)).isNotNull();
        assertThat(services.lastReceived().header(CORRELATION_ID)).isEqualTo(returned);
    }

    @Test
    void createsACorrelationIdWhenNoneIsSent_evenForARefusedRequest() {
        String returned = client.get().uri("/api/v1/accounts/1").exchange()
                .expectStatus().isUnauthorized()
                .returnResult(String.class).getResponseHeaders().getFirst(CORRELATION_ID);

        assertThat(UUID.fromString(returned)).isNotNull();
    }

    @Test
    void requestWithoutAToken_isUnauthorizedAndNotRouted() {
        client.get().uri("/api/v1/accounts/1").exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().valueEquals(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody().jsonPath("$.errorCode").isEqualTo("UNAUTHENTICATED");

        assertThat(services.received()).isEmpty();
    }

    @Test
    void invalidTokens_areUnauthorizedAndNotRouted() {
        String user = newUser();
        List<String> invalidTokens = List.of(
                TestTokens.forUser(user).audience("transfer-service").sign(),
                TestTokens.forUser(user).issuer("https://elsewhere.test/realms/corebank").sign(),
                TestTokens.forUser(user).expiredAt(Instant.now().minusSeconds(60)).sign(),
                TestTokens.forUser(user).signedByStranger().sign(),
                "not-a-token");

        invalidTokens.forEach(token -> client.get().uri("/api/v1/accounts/1")
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(token))
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().valueEquals(HttpHeaders.WWW_AUTHENTICATE, "Bearer error=\"invalid_token\"")
                .expectBody().jsonPath("$.errorCode").isEqualTo("UNAUTHENTICATED"));

        assertThat(services.received()).isEmpty();
    }

    /** Work the server starts itself runs as system:<job> (ADR-0008); no token may claim such a principal. */
    @Test
    void tokenClaimingASystemPrincipal_isUnauthorized() {
        get("/api/v1/accounts/1", TestTokens.validFor("system:posting-recovery"))
                .expectStatus().isUnauthorized();
        get("/api/v1/accounts/1", TestTokens.validFor("user with spaces"))
                .expectStatus().isUnauthorized();

        assertThat(services.received()).isEmpty();
    }

    @Test
    void unroutedPath_isForbiddenEvenWithAValidToken() {
        List.of("/actuator/env", "/api/v2/accounts", "/internal/anything").forEach(path ->
                get(path, TestTokens.validFor(newUser()))
                        .expectStatus().isForbidden()
                        .expectBody().jsonPath("$.errorCode").isEqualTo("FORBIDDEN"));

        assertThat(services.received()).isEmpty();
    }

    @Test
    void userOverTheLimit_getsTooManyRequestsAndTheServiceIsSpared() {
        String token = TestTokens.validFor(newUser());

        List<EntityExchangeResult<byte[]>> answers = untilLimited(() -> get("/api/v1/accounts/1", token),
                STANDARD_BURST);

        EntityExchangeResult<byte[]> limited = answers.getLast();
        assertThat(limited.getResponseHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
        assertThat(limited.getResponseHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(new String(limited.getResponseBody(), StandardCharsets.UTF_8))
                .contains("\"errorCode\":\"RATE_LIMITED\"");
        assertThat(services.received()).hasSize(answers.size() - 1);
    }

    @Test
    void eachUserHasTheirOwnBucket() {
        String busyUser = TestTokens.validFor(newUser());
        untilLimited(() -> get("/api/v1/accounts/1", busyUser), STANDARD_BURST);

        get("/api/v1/accounts/1", TestTokens.validFor(newUser())).expectStatus().isOk();
    }

    /** The buckets are counted per user, not per token: a fresh token of the same user does not refill it. */
    @Test
    void aNewTokenOfTheSameUser_doesNotResetTheBucket() {
        String user = newUser();

        untilLimited(() -> get("/api/v1/accounts/1", TestTokens.validFor(user)), STANDARD_BURST);
    }

    /** Creating and approving share the transfer-write bucket; reading counts against the standard one. */
    @Test
    void transferWrites_haveTheirOwnStricterLimit() {
        String user = newUser();
        AtomicInteger writes = new AtomicInteger();

        untilLimited(() -> postTransfer(writes.getAndIncrement() == 0 ? "/api/v1/transfers"
                : "/api/v1/transfers/7/approval", user), TRANSFER_WRITE_BURST);

        get("/api/v1/transfers/7", TestTokens.validFor(user)).expectStatus().isOk();
    }

    /**
     * Owner's requirement for the reversal endpoints (ADR-0016): requesting, approving and rejecting a reversal count
     * against the transfer-write limit, like the transfer writes, and reach transfer-service. Only the transfer-write
     * bucket fills; the standard one is never created, so the 429 cannot come from it.
     */
    @Test
    void reversalWrites_countAgainstTheTransferWriteLimitOnly() {
        String user = newUser();
        String request = "/api/v1/transfers/7/reversals";
        List<String> decisions = List.of(request + "/9/approval", request + "/9/rejection");
        AtomicInteger writes = new AtomicInteger();

        assertServedBy(postTransfer(request, user), FakeServices.TRANSFER_SERVICE, request);
        untilLimited(() -> postTransfer(decisions.get(writes.getAndIncrement() % decisions.size()), user),
                TRANSFER_WRITE_BURST - 1);

        redis.asGateway(commands -> {
            assertThat(commands.get(bucketTokensKey("transfer-write", user))).isNotNull();
            assertThat(commands.get(bucketTokensKey("standard", user))).isNull();
        });
        get(request + "/9", TestTokens.validFor(user)).expectStatus().isOk();
    }

    /**
     * The owner's requirement for ADR-0015: the limit is applied after token validation, because its key is the
     * token's subject. Requests with invalid tokens naming a user are refused with 401 however many there are, never
     * with 429, and leave no bucket in Redis; so nobody can empty another user's bucket with forged tokens. That user
     * then still gets the full burst with a valid token.
     */
    @Test
    void rateLimit_appliesOnlyAfterTokenValidation() {
        String victim = newUser();
        String forged = TestTokens.forUser(victim).signedByStranger().sign();
        String wrongAudience = TestTokens.forUser(victim).audience("account-service").sign();

        IntStream.range(0, STANDARD_BURST * 3).forEach(request -> {
            get("/api/v1/accounts/1", forged).expectStatus().isUnauthorized();
            get("/api/v1/accounts/1", wrongAudience).expectStatus().isUnauthorized();
        });

        redis.asGateway(commands -> {
            assertThat(commands.get(bucketTokensKey("standard", victim))).isNull();
            assertThat(commands.get(bucketTokensKey("transfer-write", victim))).isNull();
        });
        IntStream.range(0, STANDARD_BURST).forEach(request ->
                get("/api/v1/accounts/1", TestTokens.validFor(victim)).expectStatus().isOk());
        redis.asGateway(commands -> assertThat(commands.get(bucketTokensKey("standard", victim))).isNotNull());
        assertThat(services.received()).hasSize(STANDARD_BURST);
    }

    /**
     * Sends the request until it is refused with 429 and returns every answer: the first {@code burst} pass, then the
     * user is limited. The bucket script reads Redis's clock in whole seconds, so a run that crosses a second boundary
     * gets one more request (the replenish rate is 1 here); a test run takes far less than two seconds.
     */
    private static List<EntityExchangeResult<byte[]>> untilLimited(Supplier<WebTestClient.ResponseSpec> request,
                                                                   int burst) {
        List<EntityExchangeResult<byte[]>> answers = new ArrayList<>();
        while (answers.size() <= burst + ONE_SECOND_BOUNDARY_REFILL) {
            EntityExchangeResult<byte[]> answer = request.get().expectBody().returnResult();
            answers.add(answer);
            if (answer.getStatus().value() == HttpStatus.TOO_MANY_REQUESTS.value()) {
                break;
            }
        }
        assertThat(answers.subList(0, burst)).allSatisfy(answer ->
                assertThat(answer.getStatus().is2xxSuccessful()).as("within the burst").isTrue());
        assertThat(answers.getLast().getStatus().value()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS.value());
        return answers;
    }

    private WebTestClient.ResponseSpec get(String path, String token) {
        return client.get().uri(path).header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(token)).exchange();
    }

    private WebTestClient.ResponseSpec postTransfer(String path, String user) {
        return client.method(HttpMethod.POST).uri(path)
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(TestTokens.validFor(user)))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(TRANSFER_BODY)
                .exchange();
    }

    private void assertServedBy(WebTestClient.ResponseSpec response, String service, String path) {
        response.expectStatus().isOk()
                .expectHeader().valueEquals(FakeServices.SERVED_BY, service)
                .expectBody().jsonPath("$.service").isEqualTo(service);
        ReceivedRequest received = services.lastReceived();
        assertThat(received.service()).isEqualTo(service);
        assertThat(received.path()).isEqualTo(path);
    }

    private static String bucketTokensKey(String limit, String user) {
        return TokenBucketLimiter.KEY_PREFIX + "{" + limit + ":" + user + "}.tokens";
    }

    private static String newUser() {
        return UUID.randomUUID().toString();
    }
}
