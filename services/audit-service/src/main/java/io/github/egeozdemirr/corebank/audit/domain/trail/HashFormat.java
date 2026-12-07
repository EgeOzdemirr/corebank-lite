package io.github.egeozdemirr.corebank.audit.domain.trail;

import java.util.Arrays;
import java.util.Objects;

/**
 * The input layout of a record's hash (ADR-0011, ADR-0014). Each tag is the first field hashed, so a record cannot be
 * read under another layout than the one it was hashed with. A layout never changes once records use it: a new one
 * gets a new tag, and existing records keep theirs.
 */
public enum HashFormat {

    /** The message as plaintext; records written before payload encryption (ADR-0011). */
    V1("corebank-audit-chain/v1"),

    /** The encrypted message, hashed as stored, so verification needs no key (ADR-0014). */
    V2("corebank-audit-chain/v2");

    private final String tag;

    HashFormat(String tag) {
        this.tag = tag;
    }

    public String tag() {
        return tag;
    }

    /** The format a stored record names; an unknown tag means the record was changed behind the service's back. */
    public static HashFormat fromTag(String tag) {
        Objects.requireNonNull(tag, "tag");
        return Arrays.stream(values()).filter(format -> format.tag.equals(tag)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown audit hash format: " + tag));
    }
}
