package io.github.egeozdemirr.corebank.aml.domain.whitelist;

import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.exception.DomainException;
import io.github.egeozdemirr.corebank.aml.domain.exception.ErrorCategory;
import java.io.Serial;

/** Something a whitelist request names does not exist, or no longer does. */
public final class WhitelistNotFoundException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    private WhitelistNotFoundException(String errorCode, String message) {
        super(ErrorCategory.NOT_FOUND, errorCode, message);
    }

    public static WhitelistNotFoundException entry(WhitelistEntryId entry) {
        return new WhitelistNotFoundException("WHITELIST_ENTRY_NOT_FOUND", "No whitelist entry " + entry);
    }

    public static WhitelistNotFoundException sanctionsAlert(AlertId alert) {
        return new WhitelistNotFoundException("SANCTIONS_ALERT_NOT_FOUND", "No sanctions alert " + alert);
    }

    /** The note's retention period has ended (ADR-0030); the decision itself stays. */
    public static WhitelistNotFoundException note(WhitelistEntryId entry) {
        return new WhitelistNotFoundException("WHITELIST_NOTE_ERASED",
                "The note of whitelist entry " + entry + " has been erased");
    }
}
