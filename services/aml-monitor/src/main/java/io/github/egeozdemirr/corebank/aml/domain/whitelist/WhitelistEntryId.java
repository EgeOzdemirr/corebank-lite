package io.github.egeozdemirr.corebank.aml.domain.whitelist;

import java.util.Objects;
import java.util.UUID;

public record WhitelistEntryId(UUID value) {

    public WhitelistEntryId {
        Objects.requireNonNull(value, "value");
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
