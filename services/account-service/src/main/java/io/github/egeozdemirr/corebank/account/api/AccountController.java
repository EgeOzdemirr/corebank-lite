package io.github.egeozdemirr.corebank.account.api;

import io.github.egeozdemirr.corebank.account.application.AccountQueryService;
import io.github.egeozdemirr.corebank.account.application.LedgerQueryService;
import io.github.egeozdemirr.corebank.account.application.OpenAccountService;
import io.github.egeozdemirr.corebank.account.application.PageQuery;
import io.github.egeozdemirr.corebank.account.application.Requester;
import io.github.egeozdemirr.corebank.account.domain.account.Account;
import io.github.egeozdemirr.corebank.account.domain.account.AccountId;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.PositiveOrZero;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTP translation only: request to command, result to response. Business rules live in the service layer. Every
 * endpoint needs a Keycloak access token; who may call what is set in the security configuration and, for reads, by
 * the visibility rule of {@link Requester} (ADR-0012).
 */
@RestController
@RequestMapping(AccountController.BASE_PATH)
@Tag(name = "Accounts")
@SecurityRequirement(name = AccountController.BEARER_TOKEN)
public class AccountController {

    static final String BASE_PATH = "/api/v1/accounts";
    /** Name of the OpenAPI security scheme declared in the infrastructure's OpenAPI configuration. */
    public static final String BEARER_TOKEN = "bearerToken";
    static final int MAX_PAGE_SIZE = 100;
    private static final String DEFAULT_PAGE_SIZE = "20";

    private final OpenAccountService openAccountService;
    private final AccountQueryService accountQueryService;
    private final LedgerQueryService ledgerQueryService;

    public AccountController(OpenAccountService openAccountService, AccountQueryService accountQueryService,
                             LedgerQueryService ledgerQueryService) {
        this.openAccountService = openAccountService;
        this.accountQueryService = accountQueryService;
        this.ledgerQueryService = ledgerQueryService;
    }

    @PostMapping
    @Operation(summary = "Open a customer account, optionally with an opening deposit (ACCOUNT_ADMIN)")
    public ResponseEntity<AccountResponse> openAccount(@Valid @RequestBody OpenAccountRequest request) {
        Account account = openAccountService.open(request.toCommand());
        return ResponseEntity.created(URI.create(BASE_PATH + "/" + account.id()))
                .body(AccountResponse.from(account));
    }

    @GetMapping
    @Operation(summary = "List accounts, newest first (ACCOUNT_ADMIN: every account; a customer: their own; "
            + "anyone else: none)")
    public AccountPageResponse listAccounts(
            @AuthenticationPrincipal Requester requester,
            @RequestParam(defaultValue = "0") @PositiveOrZero int page,
            @RequestParam(defaultValue = DEFAULT_PAGE_SIZE) @Min(1) @Max(MAX_PAGE_SIZE) int size) {
        return AccountPageResponse.from(accountQueryService.listAccounts(new PageQuery(page, size), requester));
    }

    @GetMapping("/{accountId}")
    @Operation(summary = "Get an account (ACCOUNT_ADMIN, or the customer who owns it; others get 404)")
    public AccountResponse getAccount(@PathVariable UUID accountId, @AuthenticationPrincipal Requester requester) {
        return AccountResponse.from(accountQueryService.getAccount(new AccountId(accountId), requester));
    }

    @GetMapping("/{accountId}/balance")
    @Operation(summary = "Get the current balance of an account")
    public BalanceResponse getBalance(@PathVariable UUID accountId, @AuthenticationPrincipal Requester requester) {
        return BalanceResponse.from(accountQueryService.getBalance(new AccountId(accountId), requester));
    }

    @GetMapping("/{accountId}/ledger-entries")
    @Operation(summary = "List ledger entries of an account, newest first")
    public LedgerEntriesResponse getLedgerEntries(
            @PathVariable UUID accountId,
            @AuthenticationPrincipal Requester requester,
            @RequestParam(defaultValue = "0") @PositiveOrZero int page,
            @RequestParam(defaultValue = DEFAULT_PAGE_SIZE) @Min(1) @Max(MAX_PAGE_SIZE) int size) {
        return LedgerEntriesResponse.from(
                ledgerQueryService.getEntries(new AccountId(accountId), requester, new PageQuery(page, size)));
    }
}
