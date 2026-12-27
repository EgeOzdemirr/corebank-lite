package io.github.egeozdemirr.corebank.account.api;

import static io.github.egeozdemirr.corebank.account.support.TestAccounts.OPENED_AT;
import static io.github.egeozdemirr.corebank.account.support.TestAccounts.TRY;
import static io.github.egeozdemirr.corebank.account.support.TestAccounts.money;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;

import io.github.egeozdemirr.corebank.account.application.AccountBalance;
import io.github.egeozdemirr.corebank.account.application.AccountDetails;
import io.github.egeozdemirr.corebank.account.application.AccountViewer;
import io.github.egeozdemirr.corebank.account.application.OpenAccountCommand;
import io.github.egeozdemirr.corebank.account.application.OpenAccountService;
import io.github.egeozdemirr.corebank.account.application.PageQuery;
import io.github.egeozdemirr.corebank.account.application.PageResult;
import io.github.egeozdemirr.corebank.account.application.ViewAccountsService;
import io.github.egeozdemirr.corebank.account.domain.account.Account;
import io.github.egeozdemirr.corebank.account.domain.account.AccountId;
import io.github.egeozdemirr.corebank.account.domain.exception.AccountNotFoundException;
import io.github.egeozdemirr.corebank.account.domain.exception.InsufficientFundsException;
import io.github.egeozdemirr.corebank.account.domain.ledger.LedgerEntry;
import io.github.egeozdemirr.corebank.account.domain.ledger.Posting;
import io.github.egeozdemirr.corebank.account.domain.ledger.PostingId;
import io.github.egeozdemirr.corebank.account.domain.ledger.PostingType;
import io.github.egeozdemirr.corebank.account.domain.viewing.ViewReason;
import io.github.egeozdemirr.corebank.account.support.SyntheticData;
import io.github.egeozdemirr.corebank.account.support.TestAccounts;
import io.github.egeozdemirr.corebank.account.support.TestTokens;
import io.github.egeozdemirr.corebank.account.support.WebSecurityTestConfiguration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

@WebMvcTest(AccountController.class)
@Import(WebSecurityTestConfiguration.class)
class AccountControllerTest {

    private static final String ACCOUNTS = "/api/v1/accounts";

    @Autowired
    private MockMvcTester mvc;

    @MockitoBean
    private OpenAccountService openAccountService;

    @MockitoBean
    private ViewAccountsService viewAccountsService;

    @Test
    void openAccount_returnsCreatedWithLocationAndAccount() {
        Account account = TestAccounts.customerAccount("1500.00");
        given(openAccountService.open(any())).willReturn(account);

        MvcTestResult result = postAccount(requestJson(SyntheticData.tckn(), "TRY", "1500.00"));

        assertThat(result).hasStatus(HttpStatus.CREATED)
                .hasHeader("Location", ACCOUNTS + "/" + account.id());
        assertThat(result).bodyJson().extractingPath("$.balance.amount").isEqualTo("1500.00");
        assertThat(result).bodyJson().extractingPath("$.accountType").isEqualTo("CUSTOMER");
        assertThat(result).bodyJson().extractingPath("$.iban").asString().startsWith("TR");
        assertThat(result).bodyText().doesNotContain("holderTckn");
    }

    @Test
    void openAccount_translatesRequestIntoCommand() {
        given(openAccountService.open(any())).willReturn(TestAccounts.customerAccount("0.00"));
        String tckn = SyntheticData.tckn();

        postAccount(requestJson(tckn, "TRY", null));

        ArgumentCaptor<OpenAccountCommand> command = ArgumentCaptor.forClass(OpenAccountCommand.class);
        Mockito.verify(openAccountService).open(command.capture());
        assertThat(command.getValue().tckn().value()).isEqualTo(tckn);
        assertThat(command.getValue().currency()).isEqualTo(TRY);
        assertThat(command.getValue().openingDeposit().isZero()).isTrue();
    }

    @Test
    void openAccount_withMissingFields_isBadRequestWithErrorCode() {
        MvcTestResult result = postAccount("{}");

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.errorCode").isEqualTo("INVALID_REQUEST");
    }

    @Test
    void openAccount_withMalformedJson_isBadRequest() {
        assertThat(postAccount("{not json")).hasStatus(HttpStatus.BAD_REQUEST)
                .bodyJson().extractingPath("$.errorCode").isEqualTo("INVALID_REQUEST");
    }

    @Test
    void openAccount_withWrongTcknCheckDigits_isRejectedByTheDomain() {
        MvcTestResult result = postAccount(requestJson("10000000147", "TRY", null));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.errorCode").isEqualTo("INVALID_TCKN");
        assertThat(result).bodyText().doesNotContain("10000000147");
    }

    @Test
    void openAccount_withUnknownCurrencyCode_isBadRequest() {
        MvcTestResult result = postAccount(requestJson(SyntheticData.tckn(), "XYZ", null));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.errorCode").isEqualTo("UNSUPPORTED_CURRENCY");
    }

    @Test
    void openAccount_withThreeFractionDigits_isBadRequest() {
        assertThat(postAccount(requestJson(SyntheticData.tckn(), "TRY", "10.005")))
                .hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void getAccount_returnsAccount() {
        Account account = TestAccounts.fundingAccount(TRY);
        given(viewAccountsService.getAccount(eq(account.id()), any()))
                .willReturn(new AccountDetails(account, money("-320.00")));

        MvcTestResult result = get(ACCOUNTS + "/{id}", account.id().value()).exchange();

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.accountType").isEqualTo("FUNDING");
        assertThat(result).bodyJson().extractingPath("$.customerId").isNull();
        assertThat(result).bodyJson().extractingPath("$.balance.amount").isEqualTo("-320.00");
    }

    @Test
    void getBalance_returnsBalance() {
        Account account = TestAccounts.customerAccount("42.10");
        given(viewAccountsService.getBalance(eq(account.id()), any()))
                .willReturn(new AccountBalance(account.id(), account.iban(), account.balance()));

        MvcTestResult result = get(ACCOUNTS + "/{id}/balance", account.id().value()).exchange();

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.balance.amount").isEqualTo("42.10");
        assertThat(result).bodyJson().extractingPath("$.balance.currency").isEqualTo("TRY");
    }

    @Test
    void getBalance_ofUnknownAccount_isNotFound() {
        AccountId unknown = AccountId.newId();
        given(viewAccountsService.getBalance(eq(unknown), any())).willThrow(new AccountNotFoundException(unknown));

        MvcTestResult result = get(ACCOUNTS + "/{id}/balance", unknown.value()).exchange();

        assertThat(result).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(result).bodyJson().extractingPath("$.errorCode").isEqualTo("ACCOUNT_NOT_FOUND");
    }

    @Test
    void ruleViolation_isUnprocessableContent() {
        AccountId accountId = AccountId.newId();
        given(viewAccountsService.getAccount(eq(accountId), any()))
                .willThrow(new InsufficientFundsException(accountId));

        assertThat(get(ACCOUNTS + "/{id}", accountId.value()).exchange())
                .hasStatus(HttpStatus.UNPROCESSABLE_CONTENT)
                .bodyJson().extractingPath("$.errorCode").isEqualTo("INSUFFICIENT_FUNDS");
    }

    @Test
    void concurrentModification_isConflict() {
        AccountId accountId = AccountId.newId();
        given(viewAccountsService.getAccount(eq(accountId), any()))
                .willThrow(new OptimisticLockingFailureException("stale"));

        assertThat(get(ACCOUNTS + "/{id}", accountId.value()).exchange())
                .hasStatus(HttpStatus.CONFLICT)
                .bodyJson().extractingPath("$.errorCode").isEqualTo("CONCURRENT_MODIFICATION");
    }

    @Test
    void unexpectedError_hidesDetailsFromTheClient() {
        AccountId accountId = AccountId.newId();
        given(viewAccountsService.getAccount(eq(accountId), any()))
                .willThrow(new IllegalStateException("internal detail"));

        MvcTestResult result = get(ACCOUNTS + "/{id}", accountId.value()).exchange();

        assertThat(result).hasStatus(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(result).bodyJson().extractingPath("$.errorCode").isEqualTo("INTERNAL_ERROR");
        assertThat(result).bodyText().doesNotContain("internal detail");
    }

    @Test
    void malformedAccountId_isBadRequest() {
        assertThat(get(ACCOUNTS + "/not-a-uuid").exchange()).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void getLedgerEntries_returnsPage() {
        Account funding = TestAccounts.fundingAccount(TRY);
        Account customer = TestAccounts.customerAccount("0.00");
        Posting posting = Posting.between(PostingId.newId(), PostingType.OPENING_DEPOSIT, funding.id(),
                customer.id(), money("10.00"), OPENED_AT);
        List<LedgerEntry> lines = posting.entries().subList(1, 2);
        given(viewAccountsService.getEntries(eq(customer.id()), any(), eq(new PageQuery(0, 20))))
                .willReturn(new PageResult<>(lines, 0, 20, 1));

        MvcTestResult result = get(ACCOUNTS + "/{id}/ledger-entries", customer.id().value()).exchange();

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.entries[0].direction").isEqualTo("CREDIT");
        assertThat(result).bodyJson().extractingPath("$.entries[0].postingType").isEqualTo("OPENING_DEPOSIT");
        assertThat(result).bodyJson().extractingPath("$.totalEntries").isEqualTo(1);
    }

    @Test
    void listAccounts_returnsThePageOfTheRequestersAccounts() {
        Account account = TestAccounts.customerAccount("7.50");
        given(viewAccountsService.listAccounts(eq(new PageQuery(2, 5)), any()))
                .willReturn(new PageResult<>(List.of(new AccountDetails(account, account.balance())), 2, 5, 11));

        MvcTestResult result = get(ACCOUNTS + "?page=2&size=5").exchange();

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.accounts[0].accountId")
                .isEqualTo(account.id().value().toString());
        assertThat(result).bodyJson().extractingPath("$.accounts[0].balance.amount").isEqualTo("7.50");
        assertThat(result).bodyJson().extractingPath("$.totalAccounts").isEqualTo(11);
        assertThat(result).bodyJson().extractingPath("$.page").isEqualTo(2);
        assertThat(result).bodyText().doesNotContain("Tckn", "tckn");
    }

    @Test
    void listAccounts_defaultsToTheFirstPageAndPassesTheTokensRequester() {
        UUID customerId = UUID.randomUUID();
        given(viewAccountsService.listAccounts(any(), any())).willReturn(new PageResult<>(List.of(), 0, 20, 0));

        mvc.get().uri(ACCOUNTS)
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(TestTokens.customer(customerId))).exchange();

        ArgumentCaptor<AccountViewer> viewer = ArgumentCaptor.forClass(AccountViewer.class);
        Mockito.verify(viewAccountsService).listAccounts(eq(new PageQuery(0, 20)), viewer.capture());
        assertThat(viewer.getValue().requester().customerId().value()).isEqualTo(customerId);
        assertThat(viewer.getValue().requester().accountAdministrator()).isFalse();
    }

    @Test
    void listAccounts_withInvalidPaging_isBadRequest() {
        assertThat(get(ACCOUNTS + "?page=-1").exchange()).hasStatus(HttpStatus.BAD_REQUEST)
                .bodyJson().extractingPath("$.errorCode").isEqualTo("INVALID_REQUEST");
        assertThat(get(ACCOUNTS + "?size=0").exchange()).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(get(ACCOUNTS + "?size={size}", AccountController.MAX_PAGE_SIZE + 1).exchange())
                .hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void getLedgerEntries_withPageSizeAboveLimit_isBadRequest() {
        MvcTestResult result = get(ACCOUNTS + "/{id}/ledger-entries?size={size}", UUID.randomUUID(),
                AccountController.MAX_PAGE_SIZE + 1)
                .exchange();

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.errorCode").isEqualTo("INVALID_REQUEST");
    }

    @Test
    void correlationId_isEchoedWhenValidAndGeneratedOtherwise() {
        AccountId accountId = AccountId.newId();
        Account account = TestAccounts.customerAccount("1.00");
        given(viewAccountsService.getAccount(eq(accountId), any()))
                .willReturn(new AccountDetails(account, account.balance()));

        assertThat(get(ACCOUNTS + "/{id}", accountId.value())
                .header("X-Correlation-Id", "trace-123").exchange())
                .hasHeader("X-Correlation-Id", "trace-123");
        MvcTestResult generated = get(ACCOUNTS + "/{id}", accountId.value())
                .header("X-Correlation-Id", "bad value <script>").exchange();
        assertThat(generated.getResponse().getHeader("X-Correlation-Id"))
                .isNotEqualTo("bad value <script>")
                .matches("[0-9a-f-]{36}");
    }

    @Test
    void requester_comesFromTheTokenAndIgnoresTheActorHeader() {
        Account account = TestAccounts.customerAccount("1.00");
        UUID customerId = UUID.randomUUID();
        given(viewAccountsService.getAccount(eq(account.id()), any()))
                .willReturn(new AccountDetails(account, account.balance()));

        mvc.get().uri(ACCOUNTS + "/{id}", account.id().value())
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(TestTokens.customer(customerId)))
                .header("X-Actor-User-Id", "someone-else")
                .exchange();

        ArgumentCaptor<AccountViewer> viewer = ArgumentCaptor.forClass(AccountViewer.class);
        Mockito.verify(viewAccountsService).getAccount(eq(account.id()), viewer.capture());
        assertThat(viewer.getValue().requester().actorUserId()).isEqualTo(TestTokens.CUSTOMER_USER);
        assertThat(viewer.getValue().requester().customerId().value()).isEqualTo(customerId);
        assertThat(viewer.getValue().requester().accountAdministrator()).isFalse();
    }

    /** ADR-0037: staff say why before they see anything. */
    @ParameterizedTest
    @ValueSource(strings = {"", "/{id}", "/{id}/balance", "/{id}/ledger-entries"})
    void staffWithoutAReasonOfTheList_getBadRequestAndNothingIsRead(String path) {
        Object[] id = path.isEmpty() ? new Object[0] : new Object[] {UUID.randomUUID()};

        assertThat(getWithoutReason(ACCOUNTS + path, id).exchange()).hasStatus(HttpStatus.BAD_REQUEST)
                .bodyJson().extractingPath("$.errorCode").isEqualTo("INVALID_REQUEST");
        MvcTestResult unknown = getWithoutReason(ACCOUNTS + path, id).param("reason", "Ay\u015fe asked").exchange();
        assertThat(unknown).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(unknown).bodyText().doesNotContain("asked");
        Mockito.verifyNoInteractions(viewAccountsService);
    }

    @Test
    void theReason_reachesTheServiceForStaff_andIsIgnoredForACustomer() {
        given(viewAccountsService.listAccounts(any(), any())).willReturn(new PageResult<>(List.of(), 0, 20, 0));

        get(ACCOUNTS).exchange();
        mvc.get().uri(ACCOUNTS).param("reason", "whatever")
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(TestTokens.customer(UUID.randomUUID())))
                .exchange();

        ArgumentCaptor<AccountViewer> viewer = ArgumentCaptor.forClass(AccountViewer.class);
        Mockito.verify(viewAccountsService, Mockito.times(2)).listAccounts(any(), viewer.capture());
        assertThat(viewer.getAllValues()).extracting(AccountViewer::reason)
                .containsExactly(ViewReason.CUSTOMER_REQUEST, null);
    }

    private MockMvcTester.MockMvcRequestBuilder getWithoutReason(String uriTemplate, Object... uriVariables) {
        return mvc.get().uri(uriTemplate, uriVariables)
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(TestTokens.accountAdministrator()));
    }

    private MockMvcTester.MockMvcRequestBuilder get(String uriTemplate, Object... uriVariables) {
        return getWithoutReason(uriTemplate, uriVariables).param("reason", "CUSTOMER_REQUEST");
    }

    private MvcTestResult postAccount(String json) {
        return mvc.post().uri(ACCOUNTS)
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(TestTokens.accountAdministrator()))
                .contentType(MediaType.APPLICATION_JSON).content(json).exchange();
    }

    private static String requestJson(String tckn, String currency, String deposit) {
        String depositField = deposit == null ? "" : ", \"openingDeposit\": \"" + deposit + "\"";
        return """
                {"customerId": "%s", "holderName": "%s", "holderTckn": "%s", "currency": "%s"%s}
                """.formatted(UUID.randomUUID(), SyntheticData.fullName(), tckn, currency, depositField);
    }
}
