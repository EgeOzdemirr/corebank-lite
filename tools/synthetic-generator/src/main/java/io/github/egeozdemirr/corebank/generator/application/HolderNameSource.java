package io.github.egeozdemirr.corebank.generator.application;

import io.github.egeozdemirr.corebank.generator.domain.HolderNames;

/** Synthetic holder names, the same sequence for the same seed. */
public interface HolderNameSource {

    HolderNames forSeed(long seed);
}
