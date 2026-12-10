package io.github.egeozdemirr.corebank.transfer.api;

import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.NOW;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.POLICY;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.order;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;

import io.github.egeozdemirr.corebank.transfer.application.ApproveTransferService;
import io.github.egeozdemirr.corebank.transfer.application.CreateTransferService;
import io.github.egeozdemirr.corebank.transfer.application.RejectTransferService;
import io.github.egeozdemirr.corebank.transfer.application.TransferQueryService;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.Transfer;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.transfer.infrastructure.idempotency.InMemoryIdempotencyStoreConfiguration;
import io.github.egeozdemirr.corebank.transfer.support.TestTokens;
import io.github.egeozdemirr.corebank.transfer.support.WebSecurityTestConfiguration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** The HTTP access rules of ADR-0012, checked with tokens signed like the realm's and the production validators. */
@WebMvcTest(TransferController.class)
@Import({InMemoryIdempotencyStoreConfiguration.class, WebSecurityTestConfiguration.class})
class TransferSecurityTest {

    private static final String TRANSFERS = TransferController.BASE_PATH;
    private static final String BODY = """
            {"sourceAccountId": "%s", "targetIban": "TR53 9999 9000 0000 0000 0000 02",
             "beneficiaryName": "Mehmet Demir", "amount": {"amount": "10.00", "currency": "TRY"},
             "channel": "MOBILE"}
            """.formatted(UUID.randomUUID());

    @Autowired
    private MockMvcTester mvc;

    @MockitoBean
    private CreateTransferService createTransferService;

    @MockitoBean
    private ApproveTransferService approveTransferService;

    @MockitoBean
    private RejectTransferService rejectTransferService;

    @MockitoBean
    private TransferQueryService transferQueryService;

    @Test
    void withoutToken_isUnauthorizedWithProblemDetailsAndBearerChallenge() {
        MvcTestResult result = create(null, UUID.randomUUID().toString());

        assertThat(result).hasStatus(HttpStatus.UNAUTHORIZED).hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(result).bodyJson().extractingPath("$.errorCode").isEqualTo("UNAUTHENTICATED");
        assertThat(result.getResponse().getHeader(HttpHeaders.WWW_AUTHENTICATE)).startsWith("Bearer");
        verifyNoInteractions(createTransferService);
    }

    @Test
    void tokensThatFailValidation_areUnauthorized() {
        assertUnauthorized(TestTokens.forUser("maker-1").roles("TRANSFER_CREATE").audience("account-service").sign());
        assertUnauthorized(TestTokens.forUser("maker-1").roles("TRANSFER_CREATE")
                .issuer("https://keycloak.test/realms/other").sign());
        assertUnauthorized(TestTokens.forUser("maker-1").roles("TRANSFER_CREATE")
                .expiredAt(Instant.now().minusSeconds(600)).sign());
        assertUnauthorized(TestTokens.forUser("maker-1").roles("TRANSFER_CREATE").signedByStranger().sign());
        verifyNoInteractions(createTransferService);
    }

    /** Only the server acts as the system (ADR-0008); a token claiming it is no valid token at all. */
    @Test
    void tokenClaimingASystemActor_isUnauthorized() {
        assertUnauthorized(TestTokens.forUser("system:approval-expiry").roles("TRANSFER_CREATE")
                .customerId(TestTokens.CUSTOMER.toString()).sign());
        verifyNoInteractions(createTransferService);
    }

    @Test
    void creatingWithoutTransferCreate_isForbidden() {
        MvcTestResult result = create(TestTokens.checker("checker-1"), UUID.randomUUID().toString());

        assertThat(result).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(result).bodyJson().extractingPath("$.errorCode").isEqualTo("FORBIDDEN");
        verifyNoInteractions(createTransferService);
    }

    @Test
    void decidingWithoutTransferApprove_isForbidden() {
        String customer = TestTokens.maker("maker-1");

        assertThat(decide("approval", customer)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(decide("rejection", customer)).hasStatus(HttpStatus.FORBIDDEN);
        verifyNoInteractions(approveTransferService, rejectTransferService);
    }

    /** Access is decided before the idempotency check: a refused request does not use up the key. */
    @Test
    void refusedRequest_claimsNoIdempotencyKey() {
        Transfer transfer = Transfer.request(TransferId.newId(), order("10.00"), POLICY, NOW);
        given(createTransferService.create(any())).willReturn(transfer);
        String key = UUID.randomUUID().toString();

        assertThat(create(TestTokens.checker("maker-1"), key)).hasStatus(HttpStatus.FORBIDDEN);

        assertThat(create(TestTokens.maker("maker-1"), key)).hasStatus(HttpStatus.ACCEPTED);
    }

    /** open-banking-service relays payments over gRPC only (ADR-0026); its token opens nothing here. */
    @Test
    void relayToken_isRefusedOnTheHttpApi() {
        String relay = TestTokens.relay();

        assertThat(create(relay, UUID.randomUUID().toString())).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(read(TRANSFERS, relay)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(read(TRANSFERS + "/" + UUID.randomUUID(), relay)).hasStatus(HttpStatus.FORBIDDEN);
        verifyNoInteractions(createTransferService, transferQueryService);
    }

    /** Even a person's role given to the relay by mistake does not open the HTTP API to it. */
    @Test
    void relayToken_withAPersonsRole_isStillRefused() {
        String relayWithCreate = TestTokens.forServiceAccount(TestTokens.RELAY_CLIENT)
                .roles("PAYMENT_INITIATION", "TRANSFER_CREATE", "TRANSFER_APPROVE")
                .customerId(TestTokens.CUSTOMER.toString()).sign();

        assertThat(create(relayWithCreate, UUID.randomUUID().toString())).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(decide("approval", relayWithCreate)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(read(TRANSFERS, relayWithCreate)).hasStatus(HttpStatus.FORBIDDEN);
        verifyNoInteractions(createTransferService, approveTransferService, transferQueryService);
    }

    @Test
    void unlistedEndpoint_isDeniedEvenWithAValidToken() {
        assertThat(mvc.delete().uri(TRANSFERS + "/{id}", UUID.randomUUID())
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(TestTokens.checker("checker-1"))).exchange())
                .hasStatus(HttpStatus.FORBIDDEN);
    }

    @Test
    void apiDocumentation_isNotPublicByDefault() {
        assertThat(mvc.get().uri("/v3/api-docs").exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    private void assertUnauthorized(String token) {
        MvcTestResult result = create(token, UUID.randomUUID().toString());

        assertThat(result).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(result).bodyJson().extractingPath("$.errorCode").isEqualTo("UNAUTHENTICATED");
    }

    private MvcTestResult create(String token, String idempotencyKey) {
        MockMvcTester.MockMvcRequestBuilder request = mvc.post().uri(TRANSFERS)
                .header(TransferController.IDEMPOTENCY_KEY_HEADER, idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON).content(BODY);
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(token));
        }
        return request.exchange();
    }

    private MvcTestResult read(String uri, String token) {
        return mvc.get().uri(uri).header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(token)).exchange();
    }

    private MvcTestResult decide(String decision, String token) {
        return mvc.post().uri(TRANSFERS + "/{id}/" + decision, UUID.randomUUID())
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(token))
                .header(TransferController.IDEMPOTENCY_KEY_HEADER, UUID.randomUUID().toString()).exchange();
    }
}
