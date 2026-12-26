package io.github.egeozdemirr.corebank.evidence;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * What a pack is about, as its manifest says it.
 *
 * @param formatVersion of this type of pack, raised whenever what is in it changes
 * @param subject       the manifest's own fields of this type, in their order, such as the case's id
 * @param createdAt     also the time of every file in the archive, so the same evidence gives the same bytes
 */
public record PackDescription(int formatVersion, String packType, List<Field> subject, Instant createdAt) {

    public PackDescription {
        Objects.requireNonNull(packType, "packType");
        Objects.requireNonNull(createdAt, "createdAt");
        subject = List.copyOf(subject);
    }

    /** One field of the manifest, written as the JSON mapper writes its value. */
    public record Field(String name, Object value) {
    }
}
