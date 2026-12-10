package io.github.egeozdemirr.corebank.openbanking.api;

import io.github.egeozdemirr.corebank.openbanking.application.AccountInformationService;
import io.github.egeozdemirr.corebank.openbanking.application.Caller;
import io.github.egeozdemirr.corebank.openbanking.application.PageRequest;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Account information for a third party under a consent (ADR-0026): the consent's accounts, a balance, the
 * transactions. Every request is checked again against the consent and account-service; only ids are in the path.
 */
@RestController
@RequestMapping(AccountInformationController.PATH)
public class AccountInformationController {

    static final String PATH = TppConsentController.PATH + "/{consentId}/accounts";
    private static final String DEFAULT_PAGE_SIZE = "20";

    private final AccountInformationService information;

    public AccountInformationController(AccountInformationService information) {
        this.information = information;
    }

    @GetMapping
    public ConsentedAccountsResponse accounts(@AuthenticationPrincipal Caller caller, @PathVariable UUID consentId) {
        return ConsentedAccountsResponse.from(information.accounts(new ConsentId(consentId), caller.requireTpp()));
    }

    @GetMapping("/{accountId}/balance")
    public AccountBalanceResponse balance(@AuthenticationPrincipal Caller caller, @PathVariable UUID consentId,
                                          @PathVariable UUID accountId) {
        return AccountBalanceResponse.from(information.balance(new ConsentId(consentId), caller.requireTpp(),
                new AccountId(accountId)));
    }

    @GetMapping("/{accountId}/transactions")
    public TransactionsResponse transactions(
            @AuthenticationPrincipal Caller caller, @PathVariable UUID consentId, @PathVariable UUID accountId,
            @RequestParam(defaultValue = "0") @PositiveOrZero int page,
            @RequestParam(defaultValue = DEFAULT_PAGE_SIZE) @Min(1) @Max(PageRequest.MAX_SIZE) int size) {
        return TransactionsResponse.from(information.transactions(new ConsentId(consentId), caller.requireTpp(),
                new AccountId(accountId), new PageRequest(page, size)));
    }
}
