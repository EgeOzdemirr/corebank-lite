package io.github.egeozdemirr.corebank.aml.domain.party;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import org.junit.jupiter.api.Test;

class PartyValuesTest {

    private static final String IBAN = "TR990999990000000000001234";

    @Test
    void iban_isMaskedToItsLastFourDigits_alsoInToString() {
        Iban iban = new Iban(IBAN);

        assertThat(iban.value()).isEqualTo(IBAN);
        assertThat(iban.masked()).isEqualTo("TR** **** **** **** **** ** 1234");
        assertThat(iban).hasToString(iban.masked()).isEqualTo(new Iban(IBAN)).hasSameHashCodeAs(new Iban(IBAN));
    }

    @Test
    void iban_refusesAnythingButATurkishIban_withoutQuotingIt() {
        assertThatIllegalArgumentException().isThrownBy(() -> new Iban("DE89370400440532013000"))
                .withMessageNotContaining("DE89");
        assertThatIllegalArgumentException().isThrownBy(() -> new Iban(IBAN + "0"));
        assertThatNullPointerException().isThrownBy(() -> new Iban(null));
    }

    @Test
    void name_keepsTheFirstLetterOfEachPart_alsoInToString() {
        PartyName name = new PartyName("  Şule   Sentetik Öztürk ");

        assertThat(name.value()).isEqualTo("Şule   Sentetik Öztürk");
        assertThat(name.masked()).isEqualTo("Ş*** S*** Ö***");
        assertThat(name).hasToString("Ş*** S*** Ö***").isEqualTo(new PartyName("Şule   Sentetik Öztürk"))
                .hasSameHashCodeAs(new PartyName("Şule   Sentetik Öztürk")).isNotEqualTo(new PartyName("Şule"));
    }

    @Test
    void name_mustNotBeBlank() {
        assertThatIllegalArgumentException().isThrownBy(() -> new PartyName(" "));
        assertThatNullPointerException().isThrownBy(() -> new PartyName(null));
    }
}
