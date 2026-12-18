package io.github.egeozdemirr.corebank.aml.domain.sanctions;

import io.github.egeozdemirr.corebank.aml.domain.alert.NameBasedUuid;
import java.util.Objects;
import java.util.UUID;

/**
 * A loaded publication of a list, named by its source and its file's digest: every instance that loads the same file
 * gets the same id, so it is one version however often it is loaded.
 */
public record SanctionsListVersionId(UUID value) {

    public SanctionsListVersionId {
        Objects.requireNonNull(value, "value");
    }

    public static SanctionsListVersionId of(SanctionsSource source, ListDigest digest) {
        return new SanctionsListVersionId(NameBasedUuid.of("sanctions-list-version/" + source + "/" + digest));
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
