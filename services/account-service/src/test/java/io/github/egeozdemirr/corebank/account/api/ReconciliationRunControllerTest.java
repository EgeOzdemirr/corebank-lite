package io.github.egeozdemirr.corebank.account.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

import io.github.egeozdemirr.corebank.account.application.PageQuery;
import io.github.egeozdemirr.corebank.account.application.PageResult;
import io.github.egeozdemirr.corebank.account.application.ReadReconciliationRunsService;
import io.github.egeozdemirr.corebank.account.domain.account.AccountId;
import io.github.egeozdemirr.corebank.account.domain.exception.ReconciliationRunNotFoundException;
import io.github.egeozdemirr.corebank.account.domain.money.Money;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.Imbalance;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.ReconciliationFindings;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.ReconciliationRun;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.ReconciliationRunId;
import io.github.egeozdemirr.corebank.account.support.TestAccounts;
import io.github.egeozdemirr.corebank.account.support.TestTokens;
import io.github.egeozdemirr.corebank.account.support.WebSecurityTestConfiguration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** The reconciliation runs over HTTP (ADR-0023): read-only, AUDIT_READ only, identifiers but no personal data. */
@WebMvcTest(ReconciliationRunController.class)
@Import(WebSecurityTestConfiguration.class)
class ReconciliationRunControllerTest {

    private static final String RUNS = "/ops/reconciliation-runs";
    private static final String RUN = RUNS + "/{runId}";
    private static final String AUDITOR = "a1000000-0000-4000-8000-000000000008";
    private static final Instant STARTED = Instant.parse("2026-12-08T23:00:00Z");
    private static final Instant FINISHED = Instant.parse("2026-12-08T23:00:04Z");
    private static final String ACTOR = "system:reconciliation";

    @Autowired
    private MockMvcTester mvc;

    @MockitoBean
    private ReadReconciliationRunsService service;

    @Test
    void listRuns_returnsSummariesNewestFirstWithCountsPerCheck() {
        ReconciliationRun unbalanced = run(List.of(accountImbalance(AccountId.newId())));
        ReconciliationRun balanced = run(List.of());
        given(service.listRuns(any())).willReturn(new PageResult<>(List.of(unbalanced.summary(), balanced.summary()),
                1, 2, 7));

        MvcTestResult result = asAuditor(mvc.get().uri(RUNS + "?page=1&size=2"));

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.totalRuns").isEqualTo(7);
        assertThat(result).bodyJson().extractingPath("$.page").isEqualTo(1);
        assertThat(result).bodyJson().extractingPath("$.runs[0].runId").isEqualTo(unbalanced.id().value().toString());
        assertThat(result).bodyJson().extractingPath("$.runs[0].balanced").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.runs[0].imbalanceCounts.accountBalances").isEqualTo(1);
        assertThat(result).bodyJson().extractingPath("$.runs[0].actor").isEqualTo(ACTOR);
        assertThat(result).bodyJson().extractingPath("$.runs[0].startedAt").isEqualTo("2026-12-08T23:00:00Z");
        assertThat(result).bodyJson().extractingPath("$.runs[1].balanced").isEqualTo(true);
        assertThat(result).bodyJson().doesNotHavePath("$.runs[0].imbalances");
        ArgumentCaptor<PageQuery> query = ArgumentCaptor.forClass(PageQuery.class);
        Mockito.verify(service).listRuns(query.capture());
        assertThat(query.getValue()).isEqualTo(new PageQuery(1, 2));
    }

    @Test
    void listRuns_withoutPaging_takesTheFirstPageOfTwenty() {
        given(service.listRuns(any())).willReturn(new PageResult<>(List.of(), 0, 20, 0));

        asAuditor(mvc.get().uri(RUNS));

        Mockito.verify(service).listRuns(new PageQuery(0, 20));
    }

    @Test
    void listRuns_withTooLargeAPage_isBadRequest() {
        assertThat(asAuditor(mvc.get().uri(RUNS + "?size=101"))).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(asAuditor(mvc.get().uri(RUNS + "?page=-1"))).hasStatus(HttpStatus.BAD_REQUEST);
        Mockito.verifyNoInteractions(service);
    }

    @Test
    void getRun_returnsEveryDifference() {
        AccountId account = AccountId.newId();
        ReconciliationRun run = run(List.of(accountImbalance(account),
                Imbalance.ofCurrency(Money.of("-0.60", TestAccounts.TRY))));
        given(service.getRun(run.id())).willReturn(run);

        MvcTestResult result = asAuditor(mvc.get().uri(RUN, run.id().value()));

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.accountsChecked").isEqualTo(3);
        assertThat(result).bodyJson().extractingPath("$.postingsChecked").isEqualTo(9);
        assertThat(result).bodyJson().extractingPath("$.imbalanceCounts.currencyTotals").isEqualTo(1);
        assertThat(result).bodyJson().extractingPath("$.imbalances[0].check").isEqualTo("ACCOUNT_BALANCE");
        assertThat(result).bodyJson().extractingPath("$.imbalances[0].subject").isEqualTo(account.value().toString());
        assertThat(result).bodyJson().extractingPath("$.imbalances[0].difference.amount").isEqualTo("1.25");
        assertThat(result).bodyJson().extractingPath("$.imbalances[1].subject").isEqualTo("TRY");
        assertThat(result).bodyJson().extractingPath("$.imbalances[1].difference.amount").isEqualTo("-0.60");
    }

    /** This answer is not on record as a look at an account, so it must not show what is in one (ADR-0023). */
    @Test
    void getRun_showsNoBalance() {
        ReconciliationRun run = run(List.of(accountImbalance(AccountId.newId())));
        given(service.getRun(run.id())).willReturn(run);

        MvcTestResult result = asAuditor(mvc.get().uri(RUN, run.id().value()));

        assertThat(result).bodyJson().extractingPath("$.imbalances[0]").asMap()
                .containsOnlyKeys("check", "subject", "difference");
        assertThat(result).bodyText().doesNotContain("300.00", "301.25");
    }

    @Test
    void getRun_ofUnknownRun_isNotFound() {
        ReconciliationRunId unknown = ReconciliationRunId.newId();
        given(service.getRun(unknown)).willThrow(new ReconciliationRunNotFoundException(unknown));

        MvcTestResult result = asAuditor(mvc.get().uri(RUN, unknown.value()));

        assertThat(result).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(result).bodyJson().extractingPath("$.errorCode").isEqualTo("RECONCILIATION_RUN_NOT_FOUND");
    }

    @Test
    void getRun_withAMalformedId_isBadRequest() {
        assertThat(asAuditor(mvc.get().uri(RUNS + "/not-a-uuid"))).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void withoutToken_isUnauthorized() {
        assertThat(mvc.get().uri(RUNS).exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
        Mockito.verifyNoInteractions(service);
    }

    /** Account administrators, checkers and customers do not read the reconciliation; auditors do (ADR-0023). */
    @Test
    void withoutAuditRead_isForbidden() {
        assertForbidden(TestTokens.accountAdministrator());
        assertForbidden(TestTokens.customer(UUID.randomUUID()));
        assertForbidden(TestTokens.forUser(TestTokens.CHECKER_USER).roles("TRANSFER_APPROVE").sign());
        Mockito.verifyNoInteractions(service);
    }

    /** itgc-controls reads the runs for its control of the reconciliation (ADR-0033). */
    @Test
    void theCollector_readsTheRuns() {
        given(service.listRuns(any())).willReturn(new PageResult<>(List.of(), 0, 20, 0));
        String collector = TestTokens.forUser("itgc-collector").roles("ITGC_COLLECTOR").sign();

        assertThat(mvc.get().uri(RUNS).header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(collector)).exchange())
                .hasStatus(HttpStatus.OK);
    }

    /** Runs are recorded by the job only; the endpoint has no way to start or change one. */
    @Test
    void writes_areDenied() {
        String token = TestTokens.bearer(auditorToken());

        assertThat(mvc.post().uri(RUNS).header(HttpHeaders.AUTHORIZATION, token).exchange())
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.delete().uri(RUN, UUID.randomUUID()).header(HttpHeaders.AUTHORIZATION, token).exchange())
                .hasStatus(HttpStatus.FORBIDDEN);
        Mockito.verifyNoInteractions(service);
    }

    private void assertForbidden(String token) {
        assertThat(mvc.get().uri(RUNS).header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(token)).exchange())
                .hasStatus(HttpStatus.FORBIDDEN);
    }

    private MvcTestResult asAuditor(MockMvcTester.MockMvcRequestBuilder request) {
        return request.header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(auditorToken())).exchange();
    }

    private static String auditorToken() {
        return TestTokens.forUser(AUDITOR).roles("AUDIT_READ").sign();
    }

    private static Imbalance accountImbalance(AccountId account) {
        return Imbalance.ofAccount(account, Money.of("300.00", TestAccounts.TRY), Money.of("301.25", TestAccounts.TRY));
    }

    private static ReconciliationRun run(List<Imbalance> imbalances) {
        return new ReconciliationRun(ReconciliationRunId.newId(), STARTED, FINISHED, ACTOR,
                new ReconciliationFindings(3, 9, imbalances));
    }
}
