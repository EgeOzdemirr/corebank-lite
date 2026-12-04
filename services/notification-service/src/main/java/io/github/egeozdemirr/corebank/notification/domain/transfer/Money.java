package io.github.egeozdemirr.corebank.notification.domain.transfer;

import io.github.egeozdemirr.corebank.notification.domain.transfer.InvalidTransferOutcomeException.Violation;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.regex.Pattern;

/** An amount with its currency, scale 2 and {@code HALF_EVEN} like everywhere in corebank-lite. */
public record Money(BigDecimal amount, String currency) {

    private static final int SCALE = 2;
    private static final Pattern CURRENCY_CODE = Pattern.compile("[A-Z]{3}");

    public Money {
        if (amount == null || amount.signum() <= 0) {
            throw new InvalidTransferOutcomeException(Violation.INVALID_FIELD, "amount");
        }
        if (currency == null || !CURRENCY_CODE.matcher(currency).matches()) {
            throw new InvalidTransferOutcomeException(Violation.INVALID_FIELD, "currency");
        }
        amount = amount.setScale(SCALE, RoundingMode.HALF_EVEN);
    }

    /** Reads the decimal text of an event; anything that is not a number is an invalid event. */
    public static Money of(String amount, String currency) {
        if (amount == null) {
            throw new InvalidTransferOutcomeException(Violation.MISSING_FIELD, "amount");
        }
        try {
            return new Money(new BigDecimal(amount), currency);
        } catch (NumberFormatException exception) {
            throw new InvalidTransferOutcomeException(Violation.INVALID_FIELD, "amount", exception);
        }
    }

    /** For example {@code 1500.00 TRY}. */
    @Override
    public String toString() {
        return amount.toPlainString() + " " + currency;
    }
}
