package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.access.UserAccount;
import java.util.List;

/** The realm's accounts as itgc-controls' read-only client sees them. */
public interface UserDirectory {

    /**
     * Every person's account and the service accounts of the known clients, with their effective realm roles.
     *
     * @throws io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException if they cannot be read, or
     *         if the directory would hide roles from this service
     */
    List<UserAccount> accounts();
}
