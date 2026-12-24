package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.access.PersonAccount;
import java.util.List;

/** People's accounts, staff's and customers', without service accounts. */
public interface PeopleDirectory {

    /**
     * Every person's account with the realm roles somebody gave it; those the realm gives everybody are left out.
     *
     * @throws io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException if they cannot be read, or
     *         if the directory would hide roles from this service
     */
    List<PersonAccount> people();
}
