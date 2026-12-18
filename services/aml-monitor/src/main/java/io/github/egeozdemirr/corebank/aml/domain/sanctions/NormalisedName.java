package io.github.egeozdemirr.corebank.aml.domain.sanctions;

import java.util.List;
import java.util.Objects;

/**
 * A name as screening compares it (ADR-0031): lower-case ASCII-folded tokens, titles and company suffixes left out,
 * sorted. It may hold no token at all, when a name is nothing but a title; such a name matches nothing.
 */
public record NormalisedName(List<String> tokens) {

    public NormalisedName {
        tokens = List.copyOf(Objects.requireNonNull(tokens, "tokens"));
    }

    public boolean isEmpty() {
        return tokens.isEmpty();
    }

    /** The tokens joined by single spaces. */
    public String text() {
        return String.join(" ", tokens);
    }

    @Override
    public String toString() {
        return text();
    }
}
