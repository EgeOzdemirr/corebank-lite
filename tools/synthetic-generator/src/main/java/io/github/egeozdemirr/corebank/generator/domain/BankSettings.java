package io.github.egeozdemirr.corebank.generator.domain;

import java.math.BigDecimal;
import java.util.Currency;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The synthetic bank.
 *
 * @param bankCode the five digit code in every IBAN; it must belong to no real bank (99999)
 * @param approvalThreshold a transfer above it names a checker, as in P1's transfer policy
 * @param staff how many staff users open accounts and approve transfers
 */
public record BankSettings(String bankCode, Currency currency, BigDecimal approvalThreshold, int staff) {

    private static final Pattern BANK_CODE = Pattern.compile("\\d{5}");

    public BankSettings {
        Objects.requireNonNull(bankCode, "bankCode");
        Objects.requireNonNull(currency, "currency");
        if (!BANK_CODE.matcher(bankCode).matches()) {
            throw new IllegalArgumentException("bankCode has five digits");
        }
        Settings.positive(approvalThreshold, "approvalThreshold");
        Settings.positive(staff, "staff");
    }
}
