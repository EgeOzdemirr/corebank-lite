package io.github.egeozdemirr.corebank.audit.domain.subject;

/**
 * What a rebuilt index has and the one before it had not, and the other way round, counted in pairs of a subject and a
 * record. A pair that was missing had hidden a record from every search.
 */
public record IndexDifference(long missingBefore, long unfoundedBefore) {
}
