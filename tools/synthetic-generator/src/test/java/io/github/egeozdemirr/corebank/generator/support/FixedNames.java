package io.github.egeozdemirr.corebank.generator.support;

import io.github.egeozdemirr.corebank.generator.domain.HolderNames;

/** Numbered synthetic names, so a test can tell whether a name leaked. */
public final class FixedNames implements HolderNames {

    public static final String PREFIX = "Sentetik Kişi ";

    private int next;

    @Override
    public String next() {
        next++;
        return PREFIX + next;
    }
}
