package io.github.egeozdemirr.corebank.notification.application.port;

import io.github.egeozdemirr.corebank.notification.domain.notification.Contact;
import io.github.egeozdemirr.corebank.notification.domain.transfer.AccountId;

/** Where the holder of an account is reached. */
public interface ContactDirectory {

    Contact contactOf(AccountId accountId);
}
