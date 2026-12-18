package io.github.egeozdemirr.corebank.aml.domain.sanctions;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Compares two normalised names token by token (ADR-0031). Each token of the name with fewer tokens is paired with
 * one token of the other, best pairs first, and the pairs' similarities are summed. The sum is divided by the number
 * of tokens of the shorter name, but by no fewer than the longer name's tokens less one: one token the shorter name
 * lacks, such as a middle name, costs nothing; a second one does. A name of one token is forgiven nothing, or a given
 * name alone would match every listed name of two tokens. So {@code Kerem Yaptırımoğlu} is
 * {@code Kerem Ali Yaptırımoğlu}, and {@code Kerem} is neither.
 */
public final class NameMatcher {

    private static final int FORGIVEN_MISSING_TOKENS = 1;
    private static final int TOKENS_TO_BE_FORGIVEN = 2;

    private final TokenSimilarity tokens;

    public NameMatcher(TokenSimilarity tokens) {
        this.tokens = Objects.requireNonNull(tokens, "tokens");
    }

    public Similarity similarity(NormalisedName name, NormalisedName otherName) {
        if (name.isEmpty() || otherName.isEmpty()) {
            return Similarity.NONE;
        }
        boolean nameIsShorter = name.tokens().size() <= otherName.tokens().size();
        List<String> shorter = nameIsShorter ? name.tokens() : otherName.tokens();
        List<String> longer = nameIsShorter ? otherName.tokens() : name.tokens();
        BigDecimal paired = bestPairs(shorter, longer).stream().map(Similarity::value)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        int forgiven = shorter.size() >= TOKENS_TO_BE_FORGIVEN ? FORGIVEN_MISSING_TOKENS : 0;
        int divisor = Math.max(shorter.size(), longer.size() - forgiven);
        return new Similarity(paired.divide(BigDecimal.valueOf(divisor), MathContext.DECIMAL64).min(BigDecimal.ONE));
    }

    /** Pairs each token of {@code shorter} with a different token of {@code longer}, the most alike pairs first. */
    private List<Similarity> bestPairs(List<String> shorter, List<String> longer) {
        List<TokenPair> candidates = new ArrayList<>(shorter.size() * longer.size());
        for (int first = 0; first < shorter.size(); first++) {
            for (int second = 0; second < longer.size(); second++) {
                candidates.add(new TokenPair(first, second, tokens.of(shorter.get(first), longer.get(second))));
            }
        }
        candidates.sort(Comparator.comparing(TokenPair::similarity, Similarity.ORDER).reversed());
        BitSet usedFirst = new BitSet(shorter.size());
        BitSet usedSecond = new BitSet(longer.size());
        List<Similarity> chosen = new ArrayList<>(shorter.size());
        for (TokenPair pair : candidates) {
            if (!usedFirst.get(pair.first()) && !usedSecond.get(pair.second())) {
                usedFirst.set(pair.first());
                usedSecond.set(pair.second());
                chosen.add(pair.similarity());
            }
        }
        return chosen;
    }

    private record TokenPair(int first, int second, Similarity similarity) {
    }
}
