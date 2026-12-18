package io.github.egeozdemirr.corebank.aml.domain.sanctions;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.support.ConfiguredNameMatching;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class NameNormaliserTest {

    private static final Locale DEFAULT = Locale.getDefault();
    private static final Locale TURKISH = Locale.forLanguageTag("tr-TR");

    private final NameNormaliser normaliser = new ConfiguredNameMatching().normaliser();

    @AfterEach
    void restoreLocale() {
        Locale.setDefault(DEFAULT);
    }

    /** String.toLowerCase() turns I into ı under tr and İ into i and a combining dot under ROOT; neither may matter. */
    @Test
    void theDottedAndDotlessIsFoldAlike_underEveryDefaultLocale() {
        for (Locale locale : List.of(TURKISH, Locale.ROOT, Locale.ENGLISH)) {
            Locale.setDefault(locale);

            assertThat(text("IŞIK İLKİZ")).as(locale.toString()).isEqualTo("ilkiz isik");
            assertThat(text("ışık ilkiz")).as(locale.toString()).isEqualTo("ilkiz isik");
            assertThat(text("I\u0307LKI\u0307Z")).as("a decomposed İ under " + locale).isEqualTo("ilkiz");
        }
    }

    @Test
    void turkishLettersAndOtherDiacritics_foldToAscii() {
        assertThat(text("Şehriban Karaçalıkuş")).isEqualTo("karacalikus sehriban");
        assertThat(text("Gülsüm Çiftekavaklı")).isEqualTo("ciftekavakli gulsum");
        assertThat(text("Oğuzhan Erdemtepe")).isEqualTo("erdemtepe oguzhan");
        assertThat(text("Hâkim Îlhan Ûmran")).isEqualTo("hakim ilhan umran");
        assertThat(text("José Müller")).isEqualTo("jose muller");
    }

    @Test
    void transliterationsFoldToTheTurkishLetter() {
        assertThat(text("AYSHEGUL TEMIZCHAYIRLI")).isEqualTo(text("Ayşegül Temizçayırlı"));
        assertThat(text("Oghuzhan")).isEqualTo(text("Oğuzhan"));
        assertThat(text("Djemile")).isEqualTo(text("Cemile"));
    }

    @Test
    void compatibilityFormsPunctuationAndApostrophes_areNotPartOfAName() {
        assertThat(text("ＫＥＲＥＭ")).as("full-width letters").isEqualTo("kerem");
        assertThat(text("O'Brien-Yılmaz,  Ali")).isEqualTo("ali obrien yilmaz");
        assertThat(text("Yılmaz’ın")).isEqualTo("yilmazin");
    }

    @Test
    void titlesAndCompanyForms_areLeftOutWhereverTheyStand() {
        assertThat(text("Mehmet Hacı Dörtyolkapı")).isEqualTo("dortyolkapi mehmet");
        assertThat(text("Örnekyurt Lojistik Ltd. Şti.")).isEqualTo("lojistik ornekyurt");
        assertThat(text("ÖRNEK DENİZ TAŞIMACILIK A.Ş.")).isEqualTo(text("Ornek Deniz Tasimacilik"));
        assertThat(text("Örnekkent İnşaat Sanayi ve Ticaret Anonim Şirketi")).isEqualTo("insaat ornekkent");
        assertThat(text("Dr. Sample Trade Holding LLC")).isEqualTo("holding sample trade");
    }

    @Test
    void aNameOfNothingButTitles_isEmpty() {
        assertThat(normaliser.normalise("Hacı Dr.").isEmpty()).isTrue();
        assertThat(normaliser.normalise(" -- ").isEmpty()).isTrue();
    }

    private String text(String name) {
        return normaliser.normalise(name).text();
    }
}
