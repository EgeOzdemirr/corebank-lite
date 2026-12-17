package io.github.egeozdemirr.corebank.generator.domain;

import java.math.BigInteger;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * A Turkish IBAN of the synthetic bank: country code, check digits, the bank code, a reserved zero and a sixteen digit
 * account number. The bank code is configured and must belong to no real bank (99999 by default).
 */
public record Iban(String value) {

    private static final String COUNTRY_CODE = "TR";
    private static final String CHECK_DIGIT_PLACEHOLDER = "00";
    private static final String RESERVED_DIGIT = "0";
    private static final Pattern BANK_CODE = Pattern.compile("\\d{5}");
    private static final Pattern FORMAT = Pattern.compile("TR\\d{24}");
    private static final int ACCOUNT_NUMBER_LENGTH = 16;
    private static final int CHECK_DIGIT_BASE = 98;
    private static final BigInteger MODULUS = BigInteger.valueOf(97);
    /** ISO 13616 turns the letters T and R into these numbers before taking the remainder. */
    private static final String COUNTRY_CODE_AS_DIGITS = "2927";
    private static final int VISIBLE_PREFIX_LENGTH = 4;
    private static final int VISIBLE_SUFFIX_LENGTH = 4;

    public Iban {
        Objects.requireNonNull(value, "value");
        if (!FORMAT.matcher(value).matches()) {
            throw new IllegalArgumentException("Not a Turkish IBAN");
        }
    }

    public static Iban of(String bankCode, long accountNumber) {
        if (!BANK_CODE.matcher(bankCode).matches() || accountNumber < 0) {
            throw new IllegalArgumentException("A bank code has five digits and an account number is not negative");
        }
        String bban = bankCode + RESERVED_DIGIT
                + String.format(Locale.ROOT, "%0" + ACCOUNT_NUMBER_LENGTH + "d", accountNumber);
        BigInteger rearranged = new BigInteger(bban + COUNTRY_CODE_AS_DIGITS + CHECK_DIGIT_PLACEHOLDER);
        int checkDigits = CHECK_DIGIT_BASE - rearranged.mod(MODULUS).intValue();
        return new Iban(COUNTRY_CODE + String.format(Locale.ROOT, "%02d", checkDigits) + bban);
    }

    /** Never the whole number in a log or a message. */
    @Override
    public String toString() {
        return value.substring(0, VISIBLE_PREFIX_LENGTH) + "*".repeat(value.length() - VISIBLE_PREFIX_LENGTH
                - VISIBLE_SUFFIX_LENGTH) + value.substring(value.length() - VISIBLE_SUFFIX_LENGTH);
    }
}
