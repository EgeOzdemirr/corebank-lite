package io.github.egeozdemirr.corebank.account.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

import io.github.egeozdemirr.corebank.account.application.AccountDetails;
import io.github.egeozdemirr.corebank.account.application.AccountQueryService;
import io.github.egeozdemirr.corebank.account.application.LedgerQueryService;
import io.github.egeozdemirr.corebank.account.application.OpenAccountService;
import io.github.egeozdemirr.corebank.account.application.PageResult;
import io.github.egeozdemirr.corebank.account.domain.account.Account;
import io.github.egeozdemirr.corebank.account.support.TestAccounts;
import io.github.egeozdemirr.corebank.account.support.TestTokens;
import io.github.egeozdemirr.corebank.account.support.WebSecurityTestConfiguration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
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
@WebMvcTest(AccountController.class)
@Import(WebSecurityTestConfiguration.class)
class AccountSecurityTest {

    private static final String ACCOUNTS = "/api/v1/accounts";
    private static final String ACCOUNT = ACCOUNTS + "/{id}";
    private static final String OPENING_REQUEST = "{}";

    @Autowired
    private MockMvcTester mvc;

    @MockitoBean
    private OpenAccountService openAccountService;

    @MockitoBean
    private AccountQueryService accountQueryService;

    @MockitoBean
    private LedgerQueryService ledgerQueryService;

    @Test
    void withoutToken_isUnauthorizedWithProblemDetailsAndBearerChallenge() {
        MvcTestResult result = mvc.get().uri(ACCOUNT, UUID.randomUUID()).exchange();

        assertThat(result).hasStatus(HttpStatus.UNAUTHORIZED)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(result).bodyJson().extractingPath("$.errorCode").isEqualTo("UNAUTHENTICATED");
        assertThat(result.getResponse().getHeader(HttpHeaders.WWW_AUTHENTICATE)).startsWith("Bearer");
        Mockito.verifyNoInteractions(accountQueryService);
    }

    @Test
    void tokenForAnotherService_isUnauthorized() {
        assertUnauthorized(TestTokens.forUser(TestTokens.ACCOUNT_ADMIN_USER).roles("ACCOUNT_ADMIN")
                .audience("transfer-service").sign());
    }

    @Test
    void tokenFromAnotherIssuer_isUnauthorized() {
        assertUnauthorized(TestTokens.forUser(TestTokens.ACCOUNT_ADMIN_USER).roles("ACCOUNT_ADMIN")
                .issuer("https://keycloak.test/realms/other").sign());
    }

    @Test
    void expiredToken_isUnauthorized() {
        assertUnauthorized(TestTokens.forUser(TestTokens.ACCOUNT_ADMIN_USER).roles("ACCOUNT_ADMIN")
                .expiredAt(Instant.now().minusSeconds(600)).sign());
    }

    @Test
    void tokenSignedByAnUntrustedKey_isUnauthorized() {
        assertUnauthorized(TestTokens.forUser(TestTokens.ACCOUNT_ADMIN_USER).roles("ACCOUNT_ADMIN")
                .signedByStranger().sign());
    }

    @Test
    void tokenClaimingASystemActor_isUnauthorized() {
        assertUnauthorized(TestTokens.forUser("system:outbox-cleanup").roles("ACCOUNT_ADMIN").sign());
    }

    @Test
    void openingAnAccountWithoutAccountAdmin_isForbiddenBeforeAnyValidation() {
        String checker = TestTokens.forUser(TestTokens.CHECKER_USER).roles("TRANSFER_APPROVE").sign();

        MvcTestResult result = mvc.post().uri("/api/v1/accounts")
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(checker))
                .contentType(MediaType.APPLICATION_JSON).content(OPENING_REQUEST).exchange();

        assertThat(result).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(result).bodyJson().extractingPath("$.errorCode").isEqualTo("FORBIDDEN");
        Mockito.verifyNoInteractions(openAccountService);
    }

    @Test
    void readingAnAccount_needsOnlyAValidToken() {
        Account account = TestAccounts.customerAccount("3.00");
        given(accountQueryService.getAccount(any(), any())).willReturn(new AccountDetails(account, account.balance()));

        assertThat(mvc.get().uri(ACCOUNT, account.id().value())
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(TestTokens.customer(UUID.randomUUID())))
                .exchange())
                .hasStatus(HttpStatus.OK);
    }

    @Test
    void listingAccounts_needsAValidToken() {
        given(accountQueryService.listAccounts(any(), any())).willReturn(new PageResult<>(List.of(), 0, 20, 0));

        assertThat(mvc.get().uri(ACCOUNTS).exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.get().uri(ACCOUNTS)
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(TestTokens.customer(UUID.randomUUID())))
                .exchange())
                .hasStatus(HttpStatus.OK);
    }

    @Test
    void unlistedEndpoint_isDeniedEvenWithAValidToken() {
        assertThat(mvc.delete().uri(ACCOUNT, UUID.randomUUID())
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(TestTokens.accountAdministrator()))
                .exchange())
                .hasStatus(HttpStatus.FORBIDDEN);
    }

    @Test
    void apiDocumentation_isNotPublicByDefault() {
        assertThat(mvc.get().uri("/swagger-ui.html").exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    private void assertUnauthorized(String token) {
        MvcTestResult result = mvc.get().uri(ACCOUNT, UUID.randomUUID())
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(token)).exchange();

        assertThat(result).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(result).bodyJson().extractingPath("$.errorCode").isEqualTo("UNAUTHENTICATED");
        Mockito.verifyNoInteractions(accountQueryService);
    }
}
