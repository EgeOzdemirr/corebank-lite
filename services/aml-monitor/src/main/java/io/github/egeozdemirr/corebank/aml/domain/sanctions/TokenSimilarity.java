package io.github.egeozdemirr.corebank.aml.domain.sanctions;

/** How alike two tokens of normalised names are; Jaro-Winkler in infrastructure (ADR-0031, K8). */
public interface TokenSimilarity {

    Similarity of(String token, String otherToken);
}
