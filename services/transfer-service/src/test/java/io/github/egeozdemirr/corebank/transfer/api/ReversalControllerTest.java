package io.github.egeozdemirr.corebank.transfer.api;

import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.CHECKER;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.NOW;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.POLICY;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.order;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import io.github.egeozdemirr.corebank.transfer.application.ApproveReversalService;
import io.github.egeozdemirr.corebank.transfer.application.RejectReversalService;
import io.github.egeozdemirr.corebank.transfer.application.RequestReversalCommand;
import io.github.egeozdemirr.corebank.transfer.application.RequestReversalService;
import io.github.egeozdemirr.corebank.transfer.application.ReversalDecisionCommand;
import io.github.egeozdemirr.corebank.transfer.application.ReversalIdempotencyKeyAlreadyUsedException;
import io.github.egeozdemirr.corebank.transfer.application.ReversalQueryService;
import io.github.egeozdemirr.corebank.transfer.application.Viewer;
import io.github.egeozdemirr.corebank.transfer.domain.exception.DomainException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.ReversalAlreadyActiveException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.ReversalNotFoundException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.ReversalWindowClosedException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.TransferNotReversibleException;
import io.github.egeozdemirr.corebank.transfer.domain.policy.ReversalWindow;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalId;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalReason;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalRejection;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversal;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.Transfer;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferStatus;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import io.github.egeozdemirr.corebank.transfer.infrastructure.idempotency.InMemoryIdempotencyStoreConfiguration;
import io.github.egeozdemirr.corebank.transfer.support.TestTokens;
import io.github.egeozdemirr.corebank.transfer.support.WebSecurityTestConfiguration;
import java.time.Duration;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** HTTP translation and access rules of the reversal endpoints (ADR-0016), with the production security rules. */
@WebMvcTest(ReversalController.class)
@Import({InMemoryIdempotencyStoreConfiguration.class, WebSecurityTestConfiguration.class})
class ReversalControllerTest {

    private static final String REVERSALS = TransferController.BASE_PATH + "/{transferId}/reversals";
    private static final String BODY = """
            {"reasonCode": "DUPLICATE_TRANSFER"}
            """;
    private static final UserId REVERSER = new UserId("reverser-1");
    private static final ReversalWindow WINDOW = new ReversalWindow(Duration.ofDays(30));

    @Autowired
    private MockMvcTester mvc;

    @MockitoBean
    private RequestReversalService requestReversalService;

    @MockitoBean
    private ApproveReversalService approveReversalService;

    @MockitoBean
    private RejectReversalService rejectReversalService;

    @MockitoBean
    private ReversalQueryService reversalQueryService;

    /** Owner addition: a request answers 201 with Location, like the creation of a transfer. */
    @Test
    void request_is201WithLocationAndPendingApproval() {
        TransferReversal reversal = pendingReversal();
        given(requestReversalService.request(any())).willReturn(reversal);

        MvcTestResult result = request(reversal.transferId().value(), TestTokens.reverser(REVERSER.value()),
                UUID.randomUUID().toString(), BODY);

        assertThat(result).hasStatus(HttpStatus.CREATED).hasHeader(HttpHeaders.LOCATION,
                TransferController.BASE_PATH + "/" + reversal.transferId() + "/reversals/" + reversal.id());
        assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("PENDING_APPROVAL");
        assertThat(result).bodyJson().extractingPath("$.reasonCode").isEqualTo("DUPLICATE_TRANSFER");
        assertThat(result).bodyJson().extractingPath("$.amount.amount").isEqualTo("100.00");
        ArgumentCaptor<RequestReversalCommand> command = ArgumentCaptor.forClass(RequestReversalCommand.class);
        verify(requestReversalService).request(command.capture());
        assertThat(command.getValue().requester()).isEqualTo(REVERSER);
        assertThat(command.getValue().reason()).isEqualTo(ReversalReason.DUPLICATE_TRANSFER);
        assertThat(command.getValue().transferId()).isEqualTo(reversal.transferId());
    }

    @Test
    void requestWithoutOrWithAnUnknownReasonCode_isRefusedBeforeTheUseCase() {
        String reverser = TestTokens.reverser(REVERSER.value());

        assertThat(request(UUID.randomUUID(), reverser, UUID.randomUUID().toString(), "{}"))
                .hasStatus(HttpStatus.BAD_REQUEST).bodyJson().extractingPath("$.errorCode")
                .isEqualTo("INVALID_REQUEST");
        assertThat(request(UUID.randomUUID(), reverser, UUID.randomUUID().toString(),
                "{\"reasonCode\": \"Customer called, wants money back\"}"))
                .hasStatus(HttpStatus.BAD_REQUEST);
        verifyNoInteractions(requestReversalService);
    }

    /** Same rules as the transfer write endpoints (owner, PR 10): the key is required and a repeat is replayed. */
    @Test
    void request_needsAnIdempotencyKeyAndIsReplayedOnRepeat() {
        TransferReversal reversal = pendingReversal();
        given(requestReversalService.request(any())).willReturn(reversal);
        String reverser = TestTokens.reverser(REVERSER.value());
        String key = UUID.randomUUID().toString();

        assertThat(mvc.post().uri(REVERSALS, reversal.transferId().value())
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(reverser))
                .contentType(MediaType.APPLICATION_JSON).content(BODY).exchange())
                .hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(request(reversal.transferId().value(), reverser, key, BODY)).hasStatus(HttpStatus.CREATED);
        assertThat(request(reversal.transferId().value(), reverser, key, BODY)).hasStatus(HttpStatus.CREATED)
                .hasHeader("Idempotent-Replayed", "true");
        verify(requestReversalService, times(1)).request(any());
    }

    @Test
    void requestWithoutTransferReverse_isForbidden() {
        assertThat(request(UUID.randomUUID(), TestTokens.checker(CHECKER.value()), UUID.randomUUID().toString(),
                BODY)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(request(UUID.randomUUID(), TestTokens.maker("maker-1"), UUID.randomUUID().toString(), BODY))
                .hasStatus(HttpStatus.FORBIDDEN);
        verifyNoInteractions(requestReversalService);
    }

    @ParameterizedTest
    @MethodSource("refusedRequests")
    void refusedRequest_isMappedByCategory(DomainException refusal, HttpStatus status) {
        given(requestReversalService.request(any())).willThrow(refusal);

        assertThat(request(UUID.randomUUID(), TestTokens.reverser(REVERSER.value()), UUID.randomUUID().toString(),
                BODY)).hasStatus(status).bodyJson().extractingPath("$.errorCode").isEqualTo(refusal.errorCode());
    }

    static Stream<Arguments> refusedRequests() {
        TransferId transferId = TransferId.newId();
        return Stream.of(
                Arguments.of(new TransferNotReversibleException(transferId, TransferStatus.FAILED),
                        HttpStatus.CONFLICT),
                Arguments.of(new ReversalAlreadyActiveException(transferId), HttpStatus.CONFLICT),
                Arguments.of(new ReversalWindowClosedException(transferId, Duration.ofDays(30)),
                        HttpStatus.UNPROCESSABLE_CONTENT));
    }

    @Test
    void keyThatAlreadyCreatedAReversal_is409WithItsLocation() {
        TransferId transferId = TransferId.newId();
        ReversalId existing = ReversalId.newId();
        given(requestReversalService.request(any()))
                .willThrow(new ReversalIdempotencyKeyAlreadyUsedException(transferId, existing, null));

        MvcTestResult result = request(transferId.value(), TestTokens.reverser(REVERSER.value()),
                UUID.randomUUID().toString(), BODY);

        assertThat(result).hasStatus(HttpStatus.CONFLICT).hasHeader(HttpHeaders.LOCATION,
                TransferController.BASE_PATH + "/" + transferId + "/reversals/" + existing);
        assertThat(result).bodyJson().extractingPath("$.errorCode").isEqualTo("IDEMPOTENCY_KEY_ALREADY_USED");
    }

    @Test
    void approval_is200WhenFinishedAnd202WhenThePostingIsStillOpen() {
        TransferReversal posted = approvedReversal();
        posted.markPosted(NOW.plusSeconds(30));
        TransferReversal refused = approvedReversal();
        refused.markRefusedByLedger(new ReversalRejection("INSUFFICIENT_FUNDS"), NOW.plusSeconds(30));
        TransferReversal stillApproved = approvedReversal();
        given(approveReversalService.approve(any())).willReturn(posted, refused, stillApproved);

        assertThat(decide(posted, "approval", TestTokens.checker(CHECKER.value()))).hasStatus(HttpStatus.OK)
                .bodyJson().extractingPath("$.status").isEqualTo("POSTED");
        assertThat(decide(refused, "approval", TestTokens.checker(CHECKER.value()))).hasStatus(HttpStatus.OK)
                .bodyJson().extractingPath("$.rejectionCode").isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(decide(stillApproved, "approval", TestTokens.checker(CHECKER.value())))
                .hasStatus(HttpStatus.ACCEPTED);
    }

    @Test
    void rejection_is200WithTheReason() {
        TransferReversal rejected = pendingReversal();
        rejected.reject(CHECKER, NOW.plusSeconds(20));
        given(rejectReversalService.reject(any())).willReturn(rejected);

        assertThat(decide(rejected, "rejection", TestTokens.checker(CHECKER.value()))).hasStatus(HttpStatus.OK)
                .bodyJson().extractingPath("$.rejectionCode").isEqualTo("REJECTED_BY_CHECKER");
        ArgumentCaptor<ReversalDecisionCommand> command = ArgumentCaptor.forClass(ReversalDecisionCommand.class);
        verify(rejectReversalService).reject(command.capture());
        assertThat(command.getValue()).isEqualTo(new ReversalDecisionCommand(rejected.transferId(), rejected.id(),
                CHECKER));
    }

    /** A reverser holds no TRANSFER_APPROVE, so the realm alone already keeps them from deciding (ADR-0012). */
    @Test
    void decidingWithoutTransferApprove_isForbidden() {
        TransferReversal reversal = pendingReversal();

        assertThat(decide(reversal, "approval", TestTokens.reverser(REVERSER.value())))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(decide(reversal, "rejection", TestTokens.maker("maker-1"))).hasStatus(HttpStatus.FORBIDDEN);
        verifyNoInteractions(approveReversalService, rejectReversalService);
    }

    @Test
    void getReversal_asksTheUseCaseOnBehalfOfTheRequester() {
        TransferReversal reversal = pendingReversal();
        given(reversalQueryService.getReversal(eq(reversal.transferId()), eq(reversal.id()), any()))
                .willReturn(reversal);

        assertThat(get(reversal, TestTokens.checker(CHECKER.value()))).hasStatus(HttpStatus.OK)
                .bodyJson().extractingPath("$.requesterUserId").isEqualTo(REVERSER.value());
        ArgumentCaptor<Viewer> viewer = ArgumentCaptor.forClass(Viewer.class);
        verify(reversalQueryService).getReversal(eq(reversal.transferId()), eq(reversal.id()), viewer.capture());
        assertThat(viewer.getValue().requester().reviewer()).isTrue();
    }

    /** A customer passes the HTTP rule but gets the answer for an unknown reversal from the use case (ADR-0016). */
    @Test
    void getReversal_hiddenFromTheRequester_is404() {
        TransferReversal reversal = pendingReversal();
        given(reversalQueryService.getReversal(any(), any(), any()))
                .willThrow(new ReversalNotFoundException(reversal.id()));

        assertThat(get(reversal, TestTokens.maker("maker-1"))).hasStatus(HttpStatus.NOT_FOUND)
                .bodyJson().extractingPath("$.errorCode").isEqualTo("REVERSAL_NOT_FOUND");
    }

    private MvcTestResult request(UUID transferId, String token, String idempotencyKey, String body) {
        return mvc.post().uri(REVERSALS, transferId).header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(token))
                .header(TransferController.IDEMPOTENCY_KEY_HEADER, idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON).content(body).exchange();
    }

    private MvcTestResult decide(TransferReversal reversal, String decision, String token) {
        return mvc.post().uri(REVERSALS + "/{reversalId}/" + decision, reversal.transferId().value(),
                        reversal.id().value())
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(token))
                .header(TransferController.IDEMPOTENCY_KEY_HEADER, UUID.randomUUID().toString()).exchange();
    }

    private MvcTestResult get(TransferReversal reversal, String token) {
        return mvc.get().uri(REVERSALS + "/{reversalId}", reversal.transferId().value(), reversal.id().value())
                .param("reason", "TRANSACTION_REVIEW")
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(token)).exchange();
    }

    private static TransferReversal pendingReversal() {
        Transfer posted = Transfer.request(TransferId.newId(), order("100.00"), POLICY, NOW);
        posted.markPosted(NOW.plusSeconds(1));
        return TransferReversal.request(ReversalId.newId(), posted.snapshot(), ReversalReason.DUPLICATE_TRANSFER,
                REVERSER, WINDOW, NOW.plusSeconds(10));
    }

    private static TransferReversal approvedReversal() {
        TransferReversal reversal = pendingReversal();
        reversal.approve(CHECKER, NOW.plusSeconds(20));
        return reversal;
    }
}
