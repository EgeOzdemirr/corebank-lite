package io.github.egeozdemirr.corebank.notification.domain.transfer;

import io.github.egeozdemirr.corebank.notification.domain.transfer.InvalidTransferOutcomeException.Violation;
import java.util.regex.Pattern;

/**
 * An IBAN of which only the last four digits are kept, the form in which a customer message may show it. The full
 * IBAN is checked and then dropped, so it cannot reach a message, a log line or the database from here.
 */
public record MaskedIban(String lastFourDigits) {

    private static final Pattern TURKISH_IBAN = Pattern.compile("TR[0-9]{24}");
    private static final Pattern FOUR_DIGITS = Pattern.compile("[0-9]{4}");
    private static final int VISIBLE_DIGITS = 4;
    private static final String HIDDEN_PART = "TR** **** **** **** **** ** ";

    public MaskedIban {
        if (lastFourDigits == null || !FOUR_DIGITS.matcher(lastFourDigits).matches()) {
            throw new IllegalArgumentException("A masked IBAN keeps exactly four digits");
        }
    }

    public static MaskedIban of(String iban, String field) {
        if (iban == null) {
            throw new InvalidTransferOutcomeException(Violation.MISSING_FIELD, field);
        }
        if (!TURKISH_IBAN.matcher(iban).matches()) {
            throw new InvalidTransferOutcomeException(Violation.INVALID_FIELD, field);
        }
        return new MaskedIban(iban.substring(iban.length() - VISIBLE_DIGITS));
    }

    /** For example {@code TR** **** **** **** **** ** 1234}. */
    @Override
    public String toString() {
        return HIDDEN_PART + lastFourDigits;
    }
}
