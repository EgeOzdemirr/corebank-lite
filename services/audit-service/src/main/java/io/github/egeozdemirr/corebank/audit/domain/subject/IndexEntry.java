package io.github.egeozdemirr.corebank.audit.domain.subject;

import java.util.Objects;

/**
 * One line of the subject index: a subject's keyed hash with a record about it, or the mark that not all of the
 * record's subjects are known.
 *
 * @param content the hash in hexadecimal digits, or the mark's reason
 */
public record IndexEntry(long sequenceNumber, String content) {

    public IndexEntry {
        Objects.requireNonNull(content, "content");
    }
}
