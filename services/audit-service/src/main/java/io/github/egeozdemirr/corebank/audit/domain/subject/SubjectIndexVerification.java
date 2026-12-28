package io.github.egeozdemirr.corebank.audit.domain.subject;

import java.util.Map;
import java.util.Objects;

/**
 * What comparing one generation of the subject index with the chain found (ADR-0039).
 *
 * @param checkedRecords the records of the chain that were read
 * @param missing        entries the chain gives a reason for and the index lacks: a search would not find the record
 * @param unfounded      entries of the index the chain gives no reason for
 * @param unreadable     records whose message cannot be read, and nothing on record says why
 * @param erased         records that cannot be read because their key was destroyed on record, by the key's id; what
 *                       the index says about them can no longer be checked
 */
public record SubjectIndexVerification(int generation, long checkedRecords, Deviation missing, Deviation unfounded,
                                       Deviation unreadable, Map<Integer, Long> erased) {

    public SubjectIndexVerification {
        Objects.requireNonNull(missing, "missing");
        Objects.requireNonNull(unfounded, "unfounded");
        Objects.requireNonNull(unreadable, "unreadable");
        erased = Map.copyOf(erased);
    }

    /** Whether the index says what the chain says. A message nobody can read is not the index's fault. */
    public boolean indexMatches() {
        return missing.count() == 0 && unfounded.count() == 0;
    }
}
