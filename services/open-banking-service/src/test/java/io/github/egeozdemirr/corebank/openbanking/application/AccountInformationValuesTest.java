package io.github.egeozdemirr.corebank.openbanking.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.Currency;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The values account information is built of: a self-masking IBAN, two-digit amounts, bounded pages. */
class AccountInformationValuesTest {

    private static final String IBAN = "TR339999900000000000000001";

    @Test
    void iban_masksItselfInText_butKeepsItsValue() {
        Iban iban = new Iban(IBAN);

        assertThat(iban.value()).isEqualTo(IBAN);
        assertThat(iban.toString()).isEqualTo("****0001").doesNotContain("99999");
        assertThat(iban).isEqualTo(new Iban(IBAN)).hasSameHashCodeAs(new Iban(IBAN));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "TR33", "tr339999900000000000000001", "TR33 9999 9000 0000 0000 0000 01"})
    void iban_mustLookLikeOne(String value) {
        assertThatThrownBy(() -> new Iban(value)).isInstanceOf(IllegalArgumentException.class)
                .as("the message never repeats the value").hasMessage("Not an IBAN");
    }

    @Test
    void amount_hasExactlyTwoFractionDigits() {
        Currency lira = Currency.getInstance("TRY");

        assertThat(new Amount(new BigDecimal("1.50"), lira).value()).isEqualByComparingTo("1.5");
        assertThatThrownBy(() -> new Amount(new BigDecimal("1.5"), lira))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Amount(new BigDecimal("1.505"), lira))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @CsvSource({"-1, 20", "0, 0", "0, 101"})
    void page_isFromZeroWithAtMostAHundredLines(int page, int size) {
        assertThatThrownBy(() -> new PageRequest(page, size)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void page_acceptsTheBounds() {
        assertThat(new PageRequest(0, 1).size()).isEqualTo(1);
        assertThat(new PageRequest(3, PageRequest.MAX_SIZE).size()).isEqualTo(PageRequest.MAX_SIZE);
    }
}
