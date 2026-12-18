package io.github.egeozdemirr.corebank.aml.infrastructure.sanctions;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.Similarity;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.TokenSimilarity;
import java.math.BigDecimal;
import org.apache.commons.text.similarity.JaroWinklerSimilarity;
import org.springframework.stereotype.Component;

/**
 * Jaro-Winkler similarity of two tokens, from Apache Commons Text (ADR-0031, K8): the project guide's choice, and
 * suited to short strings that differ by a typo or a transliteration, weighting a shared beginning.
 */
@Component
public class JaroWinklerTokenSimilarity implements TokenSimilarity {

    private final JaroWinklerSimilarity jaroWinkler = new JaroWinklerSimilarity();

    @Override
    public Similarity of(String token, String otherToken) {
        return new Similarity(BigDecimal.valueOf(jaroWinkler.apply(token, otherToken)));
    }
}
