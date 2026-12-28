package io.github.egeozdemirr.corebank.audit.domain.subject;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * What a payload key encrypted.
 *
 * @param records        how many audit records' messages
 * @param newestRecordAt when the newest of them was recorded; empty if there are none
 */
public record KeyUsage(long records, Optional<Instant> newestRecordAt) {

    public KeyUsage {
        Objects.requireNonNull(newestRecordAt, "newestRecordAt");
    }
}
