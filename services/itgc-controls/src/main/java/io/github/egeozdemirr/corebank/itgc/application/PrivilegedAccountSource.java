package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.privileged.PrivilegedAccount;
import java.util.List;

/** One system's privileged accounts, read only. */
public interface PrivilegedAccountSource {

    /**
     * Every privileged account the system shows.
     *
     * @throws io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException if they cannot be read, or
     *         if the system would hide privileges from this service
     */
    List<PrivilegedAccount> privilegedAccounts();
}
