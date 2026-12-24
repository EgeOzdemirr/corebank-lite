package io.github.egeozdemirr.corebank.aml.domain.staff;

import io.github.egeozdemirr.corebank.aml.domain.exception.DomainException;
import io.github.egeozdemirr.corebank.aml.domain.exception.ErrorCategory;
import java.io.Serial;

/** A note that is too short, too long or says who somebody is. The message never quotes the note or a name. */
public final class InvalidNoteException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    private InvalidNoteException(String errorCode, String message) {
        super(ErrorCategory.RULE_VIOLATION, errorCode, message);
    }

    static InvalidNoteException length(int minimum, int maximum) {
        return new InvalidNoteException("NOTE_LENGTH",
                "The note must have " + minimum + " to " + maximum + " characters");
    }

    static InvalidNoteException personalNumber() {
        return new InvalidNoteException("NOTE_NAMES_PERSONAL_NUMBER",
                "The note must not contain an IBAN or a TCKN; the alert already names the transfers");
    }

    public static InvalidNoteException partyName() {
        return new InvalidNoteException("NOTE_NAMES_PARTY", "The note must not contain the name of a party of the alert"
                + " or the case; write their part in it, such as the customer or the beneficiary");
    }
}
