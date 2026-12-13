package io.github.egeozdemirr.corebank.openbanking.domain.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.TppClientId;
import io.github.egeozdemirr.corebank.openbanking.domain.event.PaymentClosed;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.InvalidPaymentException;
import io.github.egeozdemirr.corebank.openbanking.support.TestPayments;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.EnumSet;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The values a payment is made of: what they accept, and that the payee never shows in a log line. */
class PaymentValuesTest {

    @Test
    void creditorIban_acceptsValidTurkishIbans_andMasksItself() {
        CreditorIban iban = TestPayments.nextCreditorIban();

        assertThat(new CreditorIban(iban.value())).isEqualTo(iban).hasSameHashCodeAs(iban);
        assertThat(iban.toString()).isEqualTo("****" + iban.value().substring(22)).doesNotContain("99999");
    }

    @ParameterizedTest
    @ValueSource(strings = {"TR000000000000000000000000", "DE89370400440532013000", "TR33999990000000000000001",
        "tr330006100519786457841326", ""})
    void creditorIban_refusesAnythingElse(String candidate) {
        assertThatThrownBy(() -> new CreditorIban(candidate)).isInstanceOf(InvalidPaymentException.class);
    }

    @Test
    void creditorIban_refusesWrongCheckDigits() {
        String valid = TestPayments.nextCreditorIban().value();
        String wrongCheck = valid.substring(0, 2) + (valid.charAt(2) == '9' ? '0' : (char) (valid.charAt(2) + 1))
                + valid.substring(3);

        assertThatThrownBy(() -> new CreditorIban(wrongCheck)).isInstanceOf(InvalidPaymentException.class);
    }

    @Test
    void creditorName_isStripped_limited_andHidden() {
        CreditorName name = new CreditorName("  Sentetik Alıcı  ");

        assertThat(name.value()).isEqualTo("Sentetik Alıcı");
        assertThat(name).isEqualTo(new CreditorName("Sentetik Alıcı")).hasSameHashCodeAs(TestPayments.CREDITOR_NAME);
        assertThat(name.toString()).doesNotContain("Sentetik");
        assertThat(new CreditorName("a".repeat(CreditorName.MAX_LENGTH)).value()).hasSize(CreditorName.MAX_LENGTH);
        assertThatThrownBy(() -> new CreditorName("   ")).isInstanceOf(InvalidPaymentException.class);
        assertThatThrownBy(() -> new CreditorName("a".repeat(CreditorName.MAX_LENGTH + 1)))
                .isInstanceOf(InvalidPaymentException.class);
    }

    @Test
    void amount_isPositiveWithTwoFractionDigits() {
        Currency lira = Currency.getInstance("TRY");

        assertThat(new PaymentAmount(new BigDecimal("0.01"), lira).value()).isEqualByComparingTo("0.01");
        assertThatThrownBy(() -> new PaymentAmount(new BigDecimal("0.00"), lira))
                .isInstanceOf(InvalidPaymentException.class);
        assertThatThrownBy(() -> new PaymentAmount(new BigDecimal("-1.00"), lira))
                .isInstanceOf(InvalidPaymentException.class);
        assertThatThrownBy(() -> new PaymentAmount(new BigDecimal("1.5"), lira))
                .isInstanceOf(InvalidPaymentException.class);
    }

    @Test
    void keysCodesAndLogins_followTheirFormats() {
        assertThat(new PaymentIdempotencyKey("abc_DEF-123").value()).isEqualTo("abc_DEF-123");
        assertThatThrownBy(() -> new PaymentIdempotencyKey("with space")).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> new PaymentIdempotencyKey("k".repeat(65))).isInstanceOf(RuntimeException.class);
        assertThat(new FailureReason("DAILY_LIMIT_EXCEEDED").code()).isEqualTo("DAILY_LIMIT_EXCEEDED");
        assertThatThrownBy(() -> new FailureReason("not a code")).isInstanceOf(IllegalArgumentException.class);
        assertThat(new CustomerUserId("f1c3a0d2-login").value()).isEqualTo("f1c3a0d2-login");
        assertThatThrownBy(() -> new CustomerUserId("system:consent-expiry"))
                .as("a job's name is never a customer's login (ADR-0008)").isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CustomerUserId("")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void statuses_moveForwardOnly() {
        assertThat(PaymentStatus.RECEIVED.canBecome(PaymentStatus.AUTHORISING)).isTrue();
        assertThat(PaymentStatus.AUTHORISING.canBecome(PaymentStatus.REJECTED)).isFalse();
        assertThat(PaymentStatus.AUTHORISING.canBecome(PaymentStatus.EXPIRED))
                .as("once authorised, only transfer-service's answer ends it").isFalse();
        for (PaymentStatus finalStatus : EnumSet.of(PaymentStatus.AUTHORISED, PaymentStatus.REJECTED,
                PaymentStatus.EXPIRED, PaymentStatus.FAILED)) {
            assertThat(finalStatus.isFinal()).isTrue();
            assertThat(EnumSet.allOf(PaymentStatus.class)).noneMatch(finalStatus::canBecome);
        }
    }

    @Test
    void closedEvent_hasAFailureReasonExactlyWhenItFailed() {
        PaymentId id = PaymentId.newId();
        PaymentRequest request = TestPayments.request(new TppClientId("synthetic-tpp"),
                new ConsentId(UUID.randomUUID()), new CustomerId(UUID.randomUUID()), new AccountId(UUID.randomUUID()));
        Instant now = Instant.parse("2026-12-10T09:00:00Z");
        FailureReason reason = new FailureReason("DAILY_LIMIT_EXCEEDED");

        assertThatThrownBy(() -> new PaymentClosed(id, request, PaymentStatus.FAILED, null,
                PaymentStatus.AUTHORISING, now)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PaymentClosed(id, request, PaymentStatus.REJECTED, reason,
                PaymentStatus.RECEIVED, now)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PaymentClosed(id, request, PaymentStatus.AUTHORISED, null,
                PaymentStatus.AUTHORISING, now)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PaymentClosed(id, request, PaymentStatus.EXPIRED, null,
                PaymentStatus.EXPIRED, now)).isInstanceOf(IllegalArgumentException.class);
    }
}
