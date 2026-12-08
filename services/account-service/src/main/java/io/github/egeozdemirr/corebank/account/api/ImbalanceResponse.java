package io.github.egeozdemirr.corebank.account.api;

import io.github.egeozdemirr.corebank.account.domain.reconciliation.Imbalance;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.ImbalanceCheck;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * One difference: {@code expected} is what double entry requires, {@code recorded} what the books hold. The subject is
 * an account id, a currency code or a posting id, never an IBAN or a name.
 */
public record ImbalanceResponse(
        ImbalanceCheck check,
        @Schema(example = "6f1c2a40-8d1e-4f55-9a7e-0c2b3d4e5f60") String subject,
        MoneyResponse expected,
        MoneyResponse recorded,
        MoneyResponse difference) {

    static ImbalanceResponse from(Imbalance imbalance) {
        return new ImbalanceResponse(imbalance.check(), imbalance.subject(), MoneyResponse.from(imbalance.expected()),
                MoneyResponse.from(imbalance.recorded()), MoneyResponse.from(imbalance.difference()));
    }
}
