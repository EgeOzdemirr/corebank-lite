package io.github.egeozdemirr.corebank.aml.domain.casework;

import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import java.util.Objects;

/** What was opened (ADR-0030): identifiers only. */
public sealed interface RevealSubject {

    /** The two IBANs and the beneficiary name of a transfer the case examines. */
    record CaseTransferParties(CaseId caseId, TransferId transfer) implements RevealSubject {

        public CaseTransferParties {
            Objects.requireNonNull(caseId, "caseId");
            Objects.requireNonNull(transfer, "transfer");
        }
    }

    /** Every note of the case up to this version. */
    record CaseNotes(CaseId caseId, int version) implements RevealSubject {

        public CaseNotes {
            Objects.requireNonNull(caseId, "caseId");
        }
    }

    /** The note an analyst dismissed the alert with. */
    record DismissalNote(AlertId alert) implements RevealSubject {

        public DismissalNote {
            Objects.requireNonNull(alert, "alert");
        }
    }
}
