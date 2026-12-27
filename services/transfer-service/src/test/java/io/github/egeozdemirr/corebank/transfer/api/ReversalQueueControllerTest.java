package io.github.egeozdemirr.corebank.transfer.api;

import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.CHECKER;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.NOW;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.POLICY;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.order;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import io.github.egeozdemirr.corebank.transfer.application.PageQuery;
import io.github.egeozdemirr.corebank.transfer.application.PageResult;
import io.github.egeozdemirr.corebank.transfer.application.ReversalQueryService;
import io.github.egeozdemirr.corebank.transfer.application.Viewer;
import io.github.egeozdemirr.corebank.transfer.domain.policy.ReversalWindow;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalId;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalReason;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalStatus;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversal;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.Transfer;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import io.github.egeozdemirr.corebank.transfer.infrastructure.idempotency.InMemoryIdempotencyStoreConfiguration;
import io.github.egeozdemirr.corebank.transfer.support.TestTokens;
import io.github.egeozdemirr.corebank.transfer.support.WebSecurityTestConfiguration;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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

/** The reviewers' list of reversals (ADR-0016): HTTP translation and the production access rules. */
@WebMvcTest(ReversalQueueController.class)
@Import({InMemoryIdempotencyStoreConfiguration.class, WebSecurityTestConfiguration.class})
class ReversalQueueControllerTest {

    private static final String QUEUE = ReversalQueueController.BASE_PATH;
    private static final UserId REVERSER = new UserId("reverser-1");

    @Autowired
    private MockMvcTester mvc;

    @MockitoBean
    private ReversalQueryService reversalQueryService;

    @Test
    void checker_getsThePageWithTheReasonAndStatusFilter() {
        TransferReversal reversal = pendingReversal();
        given(reversalQueryService.listReversals(any(), any(), any()))
                .willReturn(new PageResult<>(List.of(reversal), 0, 10, 1));

        MvcTestResult result = list(TestTokens.checker(CHECKER.value()), "?status=PENDING_APPROVAL&size=10");

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.reversals[0].reversalId")
                .isEqualTo(reversal.id().value().toString());
        assertThat(result).bodyJson().extractingPath("$.reversals[0].reasonCode").isEqualTo("DUPLICATE_TRANSFER");
        assertThat(result).bodyJson().extractingPath("$.totalReversals").isEqualTo(1);
        ArgumentCaptor<Viewer> viewer = ArgumentCaptor.forClass(Viewer.class);
        verify(reversalQueryService).listReversals(eq(Optional.of(ReversalStatus.PENDING_APPROVAL)),
                eq(new PageQuery(0, 10)), viewer.capture());
        assertThat(viewer.getValue().requester().reviewer()).isTrue();
    }

    @Test
    void reverser_mayListToo() {
        given(reversalQueryService.listReversals(any(), any(), any()))
                .willReturn(new PageResult<>(List.of(), 0, 20, 0));

        assertThat(list(TestTokens.reverser(REVERSER.value()), "")).hasStatus(HttpStatus.OK);
        verify(reversalQueryService).listReversals(eq(Optional.empty()), eq(new PageQuery(0, 20)), any());
    }

    /** A customer must not even learn that a reversal exists (ADR-0016). */
    @Test
    void customer_isForbiddenAndNothingIsRead() {
        MvcTestResult result = list(TestTokens.maker("maker-1"), "");

        assertThat(result).hasStatus(HttpStatus.FORBIDDEN).hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
        verifyNoInteractions(reversalQueryService);
    }

    @Test
    void withoutToken_isUnauthorized() {
        assertThat(mvc.get().uri(QUEUE).exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
        verifyNoInteractions(reversalQueryService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"?status=CANCELLED", "?page=-1", "?size=0", "?size=101"})
    void invalidParameter_isBadRequest(String query) {
        assertThat(list(TestTokens.checker(CHECKER.value()), query)).hasStatus(HttpStatus.BAD_REQUEST);
        verifyNoInteractions(reversalQueryService);
    }

    /** ADR-0037: a reviewer says why before they see anything. */
    @ParameterizedTest
    @ValueSource(strings = {"", "?reason=", "?reason=curiosity"})
    void withoutAReasonOfTheList_isBadRequestAndNothingIsRead(String query) {
        assertThat(mvc.get().uri(QUEUE + query)
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(TestTokens.checker(CHECKER.value()))).exchange())
                .hasStatus(HttpStatus.BAD_REQUEST)
                .bodyJson().extractingPath("$.errorCode").isEqualTo("INVALID_REQUEST");
        verifyNoInteractions(reversalQueryService);
    }

    private MvcTestResult list(String token, String query) {
        return mvc.get().uri(QUEUE + query).param("reason", "TRANSACTION_REVIEW")
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(token)).exchange();
    }

    private static TransferReversal pendingReversal() {
        Transfer posted = Transfer.request(TransferId.newId(), order("100.00"), POLICY, NOW);
        posted.markPosted(NOW.plusSeconds(1));
        return TransferReversal.request(ReversalId.newId(), posted.snapshot(), ReversalReason.DUPLICATE_TRANSFER,
                REVERSER, new ReversalWindow(Duration.ofDays(30)), NOW.plusSeconds(10));
    }
}
