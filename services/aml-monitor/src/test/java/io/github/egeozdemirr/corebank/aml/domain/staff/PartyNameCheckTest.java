package io.github.egeozdemirr.corebank.aml.domain.staff;

import static org.assertj.core.api.Assertions.assertThat;


import io.github.egeozdemirr.corebank.aml.domain.party.PartyName;
import io.github.egeozdemirr.corebank.aml.support.ConfiguredNameMatching;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Which notes name a party (ADR-0034), with the ignored words the service is configured with. */
class PartyNameCheckTest {

    private final PartyNameCheck check = new PartyNameCheck(new ConfiguredNameMatching().normaliser());

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            Ahmet Yılmaz          | The contract was signed by Ahmet Yılmaz in March.
            Ahmet Yılmaz          | The contract was signed by AHMET YILMAZ in March.
            Ahmet Yılmaz          | The contract was signed by Yilmaz, Ahmet in March.
            Ahmet Yılmaz          | Sözleşmeyi Ahmet Yılmaz'ın imzaladığı görüldü.
            Ahmet Yılmaz          | Sözleşmeyi Ahmet Yılmaz’ın imzaladığı görüldü.
            Ahmet Can Yılmaz      | The contract was signed by Ahmet Yılmaz in March.
            Hacı Ahmet Yılmaz     | The contract was signed by Ahmet Yılmaz in March.
            Ahmet Yılmaz          | The contract was signed by Ahmet Hacı Yılmaz in March.
            Ayşe Şahin            | The contract was signed by Ayshe Shahin in March.
            Marco D'Angelo        | The contract was signed by Marco D'Angelo in March.
            Marco D'Angelo        | Sözleşmeyi Marco D'Angelo'nun imzaladığı görüldü.
            Örnek Tekstil A.Ş.    | Invoices of Örnek Tekstil cover the whole amount.
            Örnektaş              | Invoices of ÖRNEKTAŞ A.Ş. cover the whole amount.
            Örnektaş              | Faturalar Örnektaş'ın kayıtlarıyla uyuşuyor.
            """)
    void aPartysName_isFoundInANote(String party, String text) {
        assertThat(namesParty(text, party)).isTrue();
    }

    /** The last three are known limits: one word of a name, a name taken apart, and a suffix without an apostrophe. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            Ahmet Yılmaz          | The customer showed the sale contract of a flat.
            Ahmet Yılmaz          | The contract was signed by Mehmet Yılmazer in March.
            Deniz Kaya            | The customer rents a flat near Deniz Mahallesi.
            Ali Ali Kaya          | The names Ali and Ali Ali are of somebody else.
            A.Ş.                  | A company of the form A.Ş. sent the invoices.
            Ahmet Yılmaz          | The contract was signed by Mr. Yılmaz in March.
            Ahmet Yılmaz          | The contract was signed by Ahmet of the Yılmaz family.
            Ahmet Yılmaz          | Sözleşmeyi Ahmet Yılmazın imzaladığı görüldü.
            """)
    void otherNotes_areFine(String party, String text) {
        assertThat(namesParty(text, party)).isFalse();
    }

    @Test
    void everyPartyCounts_andWithoutAKnownNameNothingIsFound() {
        JustificationNote note = JustificationNote.of("The contract was signed by Zeynep Örnek in March.");

        assertThat(check.findsOneOf(List.of(new PartyName("Ahmet Yılmaz"), new PartyName("Zeynep Örnek")), note))
                .isTrue();
        assertThat(check.findsOneOf(List.of(), note)).isFalse();
    }

    private boolean namesParty(String text, String party) {
        return check.findsOneOf(List.of(new PartyName(party)), JustificationNote.of(text));
    }
}
