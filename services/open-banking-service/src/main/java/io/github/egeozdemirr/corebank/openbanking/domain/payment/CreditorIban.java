package io.github.egeozdemirr.corebank.openbanking.domain.payment;

import io.github.egeozdemirr.corebank.openbanking.domain.exception.InvalidPaymentException;
import java.math.BigInteger;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The payee's IBAN as the third party sent it: a Turkish IBAN whose check digits are right (ISO 13616), the rule
 * transfer-service applies too, so a mistyped IBAN is refused before the customer is asked. Personal data: stored only
 * encrypted and erased when the payment is final (ADR-0026, ADR-0014); {@link #toString()} masks it.
 */
public final class CreditorIban {

    private static final Pattern FORMAT = Pattern.compile("^TR\\d{24}$");
    private static final BigInteger CHECK_MODULUS = BigInteger.valueOf(97);
    private static final int VALID_REMAINDER = 1;
    private static final int COUNTRY_AND_CHECK_DIGITS_LENGTH = 4;
    private static final int VISIBLE_CHARACTERS = 4;

    private final String value;

    public CreditorIban(String value) {
        Objects.requireNonNull(value, "value");
        if (!FORMAT.matcher(value).matches() || !hasValidCheckDigits(value)) {
            throw new InvalidPaymentException("The payee's IBAN is not a valid Turkish IBAN");
        }
        this.value = value;
    }

    public String value() {
        return value;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof CreditorIban iban && iban.value.equals(value);
    }

    @Override
    public int hashCode() {
        return value.hashCode();
    }

    @Override
    public String toString() {
        return "****" + value.substring(value.length() - VISIBLE_CHARACTERS);
    }

    private static boolean hasValidCheckDigits(String candidate) {
        String rearranged = candidate.substring(COUNTRY_AND_CHECK_DIGITS_LENGTH)
                + candidate.substring(0, COUNTRY_AND_CHECK_DIGITS_LENGTH);
        StringBuilder digits = new StringBuilder();
        for (char character : rearranged.toCharArray()) {
            digits.append(Character.getNumericValue(character));
        }
        return new BigInteger(digits.toString()).mod(CHECK_MODULUS).intValue() == VALID_REMAINDER;
    }
}
