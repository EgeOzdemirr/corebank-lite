package io.github.egeozdemirr.corebank.aml.support;

import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidenceKey;
import io.github.egeozdemirr.corebank.aml.domain.evidence.PackKeys;
import io.github.egeozdemirr.corebank.evidence.PackKey;

/** Random keys, as the key store makes them. */
public final class TestPackKeys {

    private TestPackKeys() {
    }

    public static PackKeys random() {
        return new PackKeys(randomKey(), randomKey());
    }

    public static EvidenceKey randomKey() {
        return new EvidenceKey(PackKey.random().hex());
    }
}
