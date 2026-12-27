package io.github.egeozdemirr.corebank.transfer.infrastructure.idempotency;

import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.NOW;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.POLICY;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.order;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import io.github.egeozdemirr.corebank.crypto.KeyedHash;
import io.github.egeozdemirr.corebank.transfer.api.TransferController;
import io.github.egeozdemirr.corebank.transfer.application.AccountServiceUnavailableException;
import io.github.egeozdemirr.corebank.transfer.application.ApproveTransferService;
import io.github.egeozdemirr.corebank.transfer.application.CreateTransferService;
import io.github.egeozdemirr.corebank.transfer.application.IdempotencyKey;
import io.github.egeozdemirr.corebank.transfer.application.RejectTransferService;
import io.github.egeozdemirr.corebank.transfer.application.TransferQueryService;
import io.github.egeozdemirr.corebank.transfer.domain.exception.DailyLimitExceededException;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.Transfer;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.transfer.support.TestTokens;
import io.github.egeozdemirr.corebank.transfer.support.TestTransfers;
import io.github.egeozdemirr.corebank.transfer.support.WebSecurityTestConfiguration;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.json.JsonMapper;

/** The idempotency check in front of the controller, with an in-memory store (ADR-0006). */
@WebMvcTest(TransferController.class)
@Import({InMemoryIdempotencyStoreConfiguration.class, WebSecurityTestConfiguration.class})
@ExtendWith(OutputCaptureExtension.class)
class IdempotencyWebTest {

    private static final String TRANSFERS = "/api/v1/transfers";
    private static final String MAKER = "maker-1";
    private static final String BODY = """
            {"sourceAccountId": "%s", "targetIban": "TR539999900000000000000002", "beneficiaryName": "Mehmet Demir",
             "amount": {"amount": "%s", "currency": "TRY"}, "channel": "MOBILE"}
            """;

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private InMemoryIdempotencyStore store;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private KeyedHash idempotencyHash;

    @MockitoBean
    private CreateTransferService createTransferService;

    @MockitoBean
    private ApproveTransferService approveTransferService;

    @MockitoBean
    private RejectTransferService rejectTransferService;

    @MockitoBean
    private TransferQueryService transferQueryService;

    /** Keys are chosen by clients and may look like personal data; they never reach the log (KVKK). */
    private static final String IBAN_SHAPED_KEY = "TR159999900000000000009998";
    private static final String TCKN_SHAPED_KEY = "10000000146";

    private final String sourceAccountId = UUID.randomUUID().toString();

    @BeforeEach
    void resetStore() {
        store.reset();
    }

    @Test
    void missingKey_isRefusedBeforeTheController() {
        MvcTestResult result = mvc.post().uri(TRANSFERS).header(HttpHeaders.AUTHORIZATION, bearer(MAKER))
                .contentType(MediaType.APPLICATION_JSON).content(body("10.00")).exchange();

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST)
                .bodyJson().extractingPath("$.errorCode").isEqualTo("IDEMPOTENCY_KEY_REQUIRED");
        verifyNoInteractions(createTransferService);
    }

    @Test
    void approvalAndRejection_needAKeyToo() {
        assertThat(mvc.post().uri(TRANSFERS + "/{id}/approval", UUID.randomUUID())
                .header(HttpHeaders.AUTHORIZATION, bearer("checker-1")).exchange()).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(mvc.post().uri(TRANSFERS + "/{id}/rejection", UUID.randomUUID())
                .header(HttpHeaders.AUTHORIZATION, bearer("checker-1")).exchange()).hasStatus(HttpStatus.BAD_REQUEST);
        verifyNoInteractions(approveTransferService, rejectTransferService);
    }

    @Test
    void repeatedRequest_getsTheFirstResponseWithoutReachingTheServiceAgain() throws Exception {
        Transfer transfer = posted();
        given(createTransferService.create(any())).willReturn(transfer);
        String key = UUID.randomUUID().toString();

        MvcTestResult first = create(key, body("10.00"));
        MvcTestResult second = create(key, body("10.00").replace(", \"channel\"", ",\n \"channel\""));

        assertThat(second).hasStatus(HttpStatus.CREATED)
                .hasHeader("Location", TRANSFERS + "/" + transfer.id())
                .hasHeader("Idempotent-Replayed", "true");
        assertThat(second.getResponse().getContentAsString())
                .isEqualTo(first.getResponse().getContentAsString());
        assertThat(first.getResponse().getHeader("Idempotent-Replayed")).isNull();
        verify(createTransferService, times(1)).create(any());
    }

    @Test
    void sameKeyWithAnotherBody_isRefused() {
        given(createTransferService.create(any())).willReturn(posted());
        String key = UUID.randomUUID().toString();
        create(key, body("10.00"));

        assertThat(create(key, body("10.01"))).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT)
                .bodyJson().extractingPath("$.errorCode").isEqualTo("IDEMPOTENCY_KEY_REUSED");
        verify(createTransferService, times(1)).create(any());
    }

    @Test
    void sameKeyOnAnotherEndpoint_isRefused() {
        given(createTransferService.create(any())).willReturn(posted());
        String key = UUID.randomUUID().toString();
        create(key, body("10.00"));

        assertThat(mvc.post().uri(TRANSFERS + "/{id}/approval", UUID.randomUUID())
                .header(HttpHeaders.AUTHORIZATION, bearer(MAKER)).header("Idempotency-Key", key).exchange())
                .hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
        verifyNoInteractions(approveTransferService);
    }

    @Test
    void sameKeyFromAnotherUser_isAnotherRequest() {
        given(createTransferService.create(any())).willReturn(posted());
        String key = UUID.randomUUID().toString();
        create(key, body("10.00"));

        assertThat(mvc.post().uri(TRANSFERS).header(HttpHeaders.AUTHORIZATION, bearer("maker-2"))
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(body("10.00")).exchange())
                .hasStatus(HttpStatus.CREATED);
        verify(createTransferService, times(2)).create(any());
    }

    @Test
    void requestStillRunning_is409WithRetryAfter() {
        String key = UUID.randomUUID().toString();
        String fingerprint = new RequestFingerprint(idempotencyHash, jsonMapper).of("POST", TRANSFERS,
                body("10.00").getBytes(StandardCharsets.UTF_8));
        store.holdInProgress(IdempotencyInterceptor.storeKeyOf(idempotencyHash, MAKER, new IdempotencyKey(key)),
                fingerprint);

        assertThat(create(key, body("10.00"))).hasStatus(HttpStatus.CONFLICT)
                .hasHeader("Retry-After", "1")
                .bodyJson().extractingPath("$.errorCode").isEqualTo("IDEMPOTENCY_REQUEST_IN_PROGRESS");
        verifyNoInteractions(createTransferService);
    }

    /** Fail closed: without the store a repetition could not be recognised, so nothing is processed. */
    @Test
    void unreachableStore_is503AndNothingIsProcessed() {
        store.makeUnreachable();

        assertThat(create(UUID.randomUUID().toString(), body("10.00"))).hasStatus(HttpStatus.SERVICE_UNAVAILABLE)
                .bodyJson().extractingPath("$.errorCode").isEqualTo("IDEMPOTENCY_STORE_UNAVAILABLE");
        verifyNoInteractions(createTransferService);
    }

    /** A 5xx with nothing committed releases the key, so the same request can be sent again. */
    @Test
    void serverErrorBeforeAnyCommit_releasesTheKey() {
        given(createTransferService.create(any()))
                .willThrow(new AccountServiceUnavailableException("down", null))
                .willReturn(posted());
        String key = UUID.randomUUID().toString();

        assertThat(create(key, body("10.00"))).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(store.size()).isZero();
        assertThat(create(key, body("10.00"))).hasStatus(HttpStatus.CREATED);
    }

    /** A 4xx is the request's final answer: the same request gets it again, the service is not asked twice. */
    @Test
    void clientError_isStoredAndReplayed() {
        given(createTransferService.create(any()))
                .willThrow(new DailyLimitExceededException(TestTransfers.money("2.00"), TestTransfers.money("1.00")));
        String key = UUID.randomUUID().toString();
        create(key, body("10.00"));

        assertThat(create(key, body("10.00"))).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT)
                .hasHeader("Idempotent-Replayed", "true")
                .bodyJson().extractingPath("$.errorCode").isEqualTo("DAILY_LIMIT_EXCEEDED");
        verify(createTransferService, times(1)).create(any());
    }

    @Test
    void readsNeedNoKey() {
        given(transferQueryService.getTransfer(any(), any())).willReturn(posted());

        assertThat(mvc.get().uri(TRANSFERS + "/{id}", UUID.randomUUID()).param("reason", "COMPLAINT")
                .header(HttpHeaders.AUTHORIZATION, bearer(MAKER)).exchange()).hasStatus(HttpStatus.OK);
        assertThat(store.size()).isZero();
    }

    /** The store holds neither the user nor the client's key, only an HMAC of both (ADR-0014). */
    @Test
    void storeKey_holdsNeitherTheUserNorTheClientsKey() {
        given(createTransferService.create(any())).willReturn(posted());

        assertThat(create(IBAN_SHAPED_KEY, body("10.00"))).hasStatus(HttpStatus.CREATED);

        assertThat(store.storeKeys()).singleElement().asString()
                .startsWith(IdempotencyInterceptor.KEY_PREFIX)
                .doesNotContain(IBAN_SHAPED_KEY, MAKER)
                .hasSize(IdempotencyInterceptor.KEY_PREFIX.length() + KeyedHash.LENGTH_BYTES * 2);
    }

    @Test
    void lostLease_isLoggedWithTheTransferAndStatusOnly(CapturedOutput output) {
        Transfer transfer = posted();
        given(createTransferService.create(any())).willAnswer(invocation -> {
            store.reset();
            return transfer;
        });

        assertThat(create(IBAN_SHAPED_KEY, body("10.00"))).hasStatus(HttpStatus.CREATED);

        assertThat(output.getOut()).contains("WARN", "resource=" + TRANSFERS + "/" + transfer.id(), "status=201")
                .doesNotContain(IBAN_SHAPED_KEY, MAKER);
    }

    @Test
    void storeLostAfterTheResponse_isLoggedWithTheTransferStatusAndErrorTypeOnly(CapturedOutput output) {
        Transfer transfer = posted();
        given(createTransferService.create(any())).willAnswer(invocation -> {
            store.makeUnreachable();
            return transfer;
        });

        assertThat(create(TCKN_SHAPED_KEY, body("10.00"))).hasStatus(HttpStatus.CREATED);

        assertThat(output.getOut()).contains("ERROR", "resource=" + TRANSFERS + "/" + transfer.id(), "status=201",
                "errorType=DataAccessResourceFailureException").doesNotContain(TCKN_SHAPED_KEY, MAKER);
    }

    private MvcTestResult create(String key, String body) {
        return mvc.post().uri(TRANSFERS).header(HttpHeaders.AUTHORIZATION, bearer(MAKER)).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(body).exchange();
    }

    private String body(String amount) {
        return BODY.formatted(sourceAccountId, amount);
    }

    private static Transfer posted() {
        Transfer transfer = Transfer.request(TransferId.newId(), order("10.00"), POLICY, NOW);
        transfer.markPosted(NOW.plusSeconds(1));
        return transfer;
    }

    /**
     * A token allowed on every write endpoint, so these tests reach the idempotency check wherever they send it. The
     * realm never gives one person both roles; the access rules have their own test.
     */
    private static String bearer(String user) {
        return TestTokens.bearer(TestTokens.forUser(user).roles("TRANSFER_CREATE", "TRANSFER_APPROVE")
                .customerId(TestTokens.CUSTOMER.toString()).sign());
    }
}
