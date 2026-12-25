package io.github.egeozdemirr.corebank.itgc.application;

import java.time.Instant;

/** The logins the realm has on record. */
public interface LoginRecords {

    /**
     * Since when logins are on record without a break this service could notice.
     *
     * @throws io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException if they cannot be read, or
     *         if logins are not recorded at the moment
     */
    Instant observedSince();

    boolean loggedInSince(String accountId, Instant since);
}
