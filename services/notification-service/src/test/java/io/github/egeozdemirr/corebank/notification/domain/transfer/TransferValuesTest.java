package io.github.egeozdemirr.corebank.notification.domain.transfer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.notification.domain.transfer.InvalidTransferOutcomeException.Violation;
import io.github.egeozdemirr.corebank.notification.support.TestEvents;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TransferValuesTest {

    @Test
    void maskedIban_keepsOnlyTheLastFourDigits() {
        MaskedIban masked = MaskedIban.of(TestEvents.SOURCE_IBAN, "sourceIban");

        assertThat(masked.lastFourDigits()).isEqualTo("1111");
        assertThat(masked).hasToString("TR** **** **** **** **** ** 1111");
        assertThat(masked.toString()).doesNotContain(TestEvents.SOURCE_IBAN.substring(0, 10));
    }

    @Test
    void maskedIban_refusesAMissingIban() {
        assertThatThrownBy(() -> MaskedIban.of(null, "targetIban"))
                .isInstanceOfSatisfying(InvalidTransferOutcomeException.class,
                        invalid -> assertThat(invalid.violation()).isEqualTo(Violation.MISSING_FIELD))
                .hasMessage("Transfer outcome cannot be processed: MISSING_FIELD (targetIban)");
    }

    @ParameterizedTest
    @ValueSource(strings = {"TR99099999000000000000111", "DE990999990000000000001111", "TR99099999000000000000111X"})
    void maskedIban_refusesWhatIsNotATurkishIbanWithoutQuotingIt(String iban) {
        assertThatThrownBy(() -> MaskedIban.of(iban, "sourceIban"))
                .isInstanceOfSatisfying(InvalidTransferOutcomeException.class,
                        invalid -> assertThat(invalid.violation()).isEqualTo(Violation.INVALID_FIELD))
                .message().doesNotContain(iban);
    }

    @ParameterizedTest
    @ValueSource(strings = {"123", "12345", "12a4"})
    void maskedIban_keepsExactlyFourDigits(String digits) {
        assertThatThrownBy(() -> new MaskedIban(digits)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void money_hasScaleTwoAndRoundsHalfEven() {
        assertThat(Money.of("1500.5", "TRY")).hasToString("1500.50 TRY");
        assertThat(Money.of("0.125", "TRY").amount()).isEqualByComparingTo(new BigDecimal("0.12"));
        assertThat(Money.of("0.135", "TRY").amount()).isEqualByComparingTo(new BigDecimal("0.14"));
    }

    @Test
    void money_refusesInvalidAmountsAndCurrencies() {
        assertThat(violationOf(() -> Money.of(null, "TRY"))).isEqualTo(Violation.MISSING_FIELD);
        assertThat(violationOf(() -> Money.of("abc", "TRY"))).isEqualTo(Violation.INVALID_FIELD);
        assertThat(violationOf(() -> Money.of("0.00", "TRY"))).isEqualTo(Violation.INVALID_FIELD);
        assertThat(violationOf(() -> Money.of("-1", "TRY"))).isEqualTo(Violation.INVALID_FIELD);
        assertThat(violationOf(() -> Money.of("1", "try"))).isEqualTo(Violation.INVALID_FIELD);
        assertThat(violationOf(() -> Money.of("1", null))).isEqualTo(Violation.INVALID_FIELD);
    }

    /** The parser's message quotes the text it failed on; only the cause's type survives. */
    @Test
    void parseFailureCause_isKeptWithoutItsMessage() {
        String quoted = TestEvents.SOURCE_IBAN;

        assertThatThrownBy(() -> Money.of(quoted, "TRY"))
                .isInstanceOf(InvalidTransferOutcomeException.class)
                .cause().hasMessageContaining(NumberFormatException.class.getName())
                .hasMessageNotContaining(quoted);
    }

    @Test
    void failedOutcome_needsAStableCode() {
        assertThat(new Outcome.Failed("APPROVAL_EXPIRED").failureCode()).isEqualTo("APPROVAL_EXPIRED");
        assertThat(violationOf(() -> new Outcome.Failed(null))).isEqualTo(Violation.MISSING_FIELD);
        assertThat(violationOf(() -> new Outcome.Failed("insufficient funds"))).isEqualTo(Violation.INVALID_FIELD);
    }

    @Test
    void identifiers_printTheirUuid() {
        UUID value = UUID.randomUUID();

        assertThat(new AccountId(value)).hasToString(value.toString());
        assertThat(new TransferId(value)).hasToString(value.toString());
        assertThatThrownBy(() -> new AccountId(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new TransferId(null)).isInstanceOf(NullPointerException.class);
    }

    private static Violation violationOf(Runnable action) {
        try {
            action.run();
        } catch (InvalidTransferOutcomeException invalid) {
            return invalid.violation();
        }
        throw new AssertionError("Expected an invalid transfer outcome");
    }
}
