package io.github.egeozdemirr.corebank.openbanking.support;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.TppClientId;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.Creditor;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.CreditorIban;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.CreditorName;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.Payment;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentAmount;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentId;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentIdempotencyKey;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentRequest;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Currency;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/** Synthetic payments: the synthetic bank code 99999 and invented payee names only. */
public final class TestPayments {

    public static final Currency TRY = Currency.getInstance("TRY");
    public static final Duration WINDOW = Duration.ofMinutes(15);
    public static final CreditorName CREDITOR_NAME = new CreditorName("Sentetik Alıcı");

    private static final String COUNTRY = "TR";
    private static final String SYNTHETIC_BANK_CODE = "999990";
    private static final String ACCOUNT_NUMBER_FORMAT = "%016d";
    private static final BigInteger IBAN_MODULUS = BigInteger.valueOf(97);
    private static final int CHECK_BASE = 98;
    /** "TR00" with the letters as ISO 13616 numbers: T=29, R=27. */
    private static final String COUNTRY_DIGITS = "292700";
    private static final AtomicLong NEXT_ACCOUNT_NUMBER = new AtomicLong(1);

    private TestPayments() {
    }

    /** A valid Turkish IBAN of the synthetic bank, different on every call. */
    public static CreditorIban nextCreditorIban() {
        String bban = SYNTHETIC_BANK_CODE
                + String.format(Locale.ROOT, ACCOUNT_NUMBER_FORMAT, NEXT_ACCOUNT_NUMBER.getAndIncrement());
        int check = CHECK_BASE - new BigInteger(bban + COUNTRY_DIGITS).mod(IBAN_MODULUS).intValue();
        return new CreditorIban(COUNTRY + String.format(Locale.ROOT, "%02d", check) + bban);
    }

    public static Creditor creditor() {
        return new Creditor(nextCreditorIban(), CREDITOR_NAME);
    }

    public static PaymentAmount amount(String value) {
        return new PaymentAmount(new BigDecimal(value), TRY);
    }

    public static PaymentRequest request(TppClientId tpp, ConsentId consent, CustomerId customer, AccountId debtor) {
        return new PaymentRequest(tpp, new PaymentIdempotencyKey("key-" + UUID.randomUUID()), consent, customer,
                debtor, amount("125.50"));
    }

    /** A payment received now under the given request; instants in microseconds, like PostgreSQL's. */
    public static Payment received(PaymentRequest request, Instant now) {
        return Payment.receive(PaymentId.newId(), request, creditor(), WINDOW, now.truncatedTo(ChronoUnit.MICROS));
    }
}
