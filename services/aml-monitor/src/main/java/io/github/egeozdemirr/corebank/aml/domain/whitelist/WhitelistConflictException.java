package io.github.egeozdemirr.corebank.aml.domain.whitelist;

import io.github.egeozdemirr.corebank.aml.domain.exception.DomainException;
import io.github.egeozdemirr.corebank.aml.domain.exception.ErrorCategory;
import java.io.Serial;

/** The request contradicts the whitelist's current state, such as a second open entry for the same match. */
public final class WhitelistConflictException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    private WhitelistConflictException(String errorCode, String message) {
        super(ErrorCategory.CONFLICT, errorCode, message);
    }

    public static WhitelistConflictException alreadyOpen() {
        return new WhitelistConflictException("WHITELIST_ENTRY_ALREADY_OPEN",
                "This match already has a whitelist entry that is proposed or in force");
    }

    public static WhitelistConflictException notProposed() {
        return new WhitelistConflictException("WHITELIST_ENTRY_NOT_PROPOSED",
                "The whitelist entry has already been decided");
    }

    public static WhitelistConflictException notInForce() {
        return new WhitelistConflictException("WHITELIST_ENTRY_NOT_IN_FORCE",
                "Only an approved whitelist entry that has not ended can be revoked");
    }

    public static WhitelistConflictException listedEntryChanged() {
        return new WhitelistConflictException("LISTED_ENTRY_CHANGED",
                "The list no longer describes the entry as it did for this alert");
    }
}
