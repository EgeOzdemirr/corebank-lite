package io.github.egeozdemirr.corebank.itgc.domain.review;

/** What a reviewer says about an account's access. Neither changes anything in the system it is about. */
public enum ReviewVerdict {
    KEEP,
    /** A recommendation to whoever administers users; ITGC-AR-01 checks that they followed it. */
    REMOVE
}
