package io.github.egeozdemirr.corebank.openbanking.api;

import io.github.egeozdemirr.corebank.openbanking.domain.exception.InvalidPaymentException;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentAmount;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import java.util.Currency;

/** An amount as a decimal string with exactly two fraction digits, never a JSON number, and its currency. */
public record PaymentAmountRequest(@NotNull @Pattern(regexp = "(0|[1-9][0-9]{0,16})\\.[0-9]{2}") String amount,
                                   @NotNull @Pattern(regexp = "[A-Z]{3}") String currency) {

    PaymentAmount toAmount() {
        Currency known = Currency.getAvailableCurrencies().stream()
                .filter(candidate -> candidate.getCurrencyCode().equals(currency)).findFirst()
                .orElseThrow(() -> new InvalidPaymentException("Unknown currency " + currency));
        return new PaymentAmount(new BigDecimal(amount), known);
    }
}
