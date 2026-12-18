package io.github.egeozdemirr.corebank.aml.domain.sanctions;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.support.ConfiguredNameMatching;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Token-based matching with the service's normalisation and Jaro-Winkler (ADR-0031). */
class NameMatcherTest {

    private static final BigDecimal VERY_ALIKE = new BigDecimal("0.95");
    private static final BigDecimal UNALIKE = new BigDecimal("0.80");

    private final ConfiguredNameMatching matching = new ConfiguredNameMatching();

    @Test
    void theSameName_inAnotherOrderCaseOrSpelling_isTheSame() {
        assertThat(score("Kerem Ali Yaptırımoğlu", "YAPTIRIMOGLU, Kerem Ali")).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(score("Ayşegül Temizçayırlı", "AYSHEGUL TEMIZCHAYIRLI")).isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    void oneMissingMiddleName_costsNothing_aSecondOneDoes() {
        assertThat(score("Kerem Yaptırımoğlu", "Kerem Ali Yaptırımoğlu")).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(score("Halil Öztopraklı", "Halil İbrahim Öztopraklı")).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(score("Kerem", "Kerem Ali Yaptırımoğlu")).isLessThan(UNALIKE);
        assertThat(score("Kerem", "Kerem Yaptırımoğlu")).as("a given name alone").isLessThan(UNALIKE);
    }

    @Test
    void aTypo_isVeryAlike() {
        assertThat(score("Kerem Ali Yaptırımğolu", "Kerem Ali Yaptırımoğlu")).isGreaterThan(VERY_ALIKE);
        assertThat(score("Şehriban Karaçalkuş", "Şehriban Karaçalıkuş")).isGreaterThan(VERY_ALIKE);
    }

    @Test
    void anotherPersonWithTheSameSurname_isNotAlike() {
        assertThat(score("Ahmet Yaptırımoğlu", "Kerem Ali Yaptırımoğlu")).isLessThan(UNALIKE);
        assertThat(score("Mehmet Kumtepeli", "Mehmet Hacı Dörtyolkapı")).isLessThan(UNALIKE);
    }

    @Test
    void anEmptyName_matchesNothing() {
        NameMatcher matcher = new NameMatcher((token, other) -> Similarity.SAME);

        assertThat(matcher.similarity(new NormalisedName(List.of()), new NormalisedName(List.of("a"))))
                .isEqualTo(Similarity.NONE);
    }

    @Test
    void aSimilarityIsKeptToFourDecimals_andComparedWithAThreshold() {
        Similarity similarity = new Similarity(new BigDecimal("0.912345"));

        assertThat(similarity.value()).isEqualByComparingTo("0.9123");
        assertThat(similarity.reaches(new MatchThreshold(new BigDecimal("0.9123")))).isTrue();
        assertThat(similarity.reaches(new MatchThreshold(new BigDecimal("0.9124")))).isFalse();
    }

    private BigDecimal score(String name, String listedName) {
        return matching.similarity(name, listedName).value();
    }
}
