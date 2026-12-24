package io.github.egeozdemirr.corebank.aml.domain.casework;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import java.util.Objects;

/** What a note is written about, with the account it belongs to. */
public sealed interface NoteSubject {

    AccountId account();

    /** An alert: a dismissal's note, or a whitelist proposal's. */
    record OfAlert(AlertId alert, AccountId account) implements NoteSubject {

        public OfAlert {
            Objects.requireNonNull(alert, "alert");
            Objects.requireNonNull(account, "account");
        }
    }

    /** A case, with the account of the alert it was opened with. */
    record OfCase(CaseId caseId, AccountId account) implements NoteSubject {

        public OfCase {
            Objects.requireNonNull(caseId, "caseId");
            Objects.requireNonNull(account, "account");
        }
    }
}
