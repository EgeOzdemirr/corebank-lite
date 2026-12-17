package io.github.egeozdemirr.corebank.generator.domain;

/** Where holder names come from: synthetic names only, the same ones in the same order for a seed. */
public interface HolderNames {

    String next();
}
