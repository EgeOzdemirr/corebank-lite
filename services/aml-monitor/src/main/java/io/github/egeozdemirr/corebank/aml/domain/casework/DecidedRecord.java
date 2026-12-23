package io.github.egeozdemirr.corebank.aml.domain.casework;

import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import java.util.Objects;

/** The two ways an alert's record ends (ADR-0032), each deleted as a whole. */
public sealed interface DecidedRecord {

    /** A closed case with everything in it. */
    record ClosedCase(CaseId id) implements DecidedRecord {

        public ClosedCase {
            Objects.requireNonNull(id, "id");
        }
    }

    /** An alert dismissed without a case. */
    record DismissedAlert(AlertId id) implements DecidedRecord {

        public DismissedAlert {
            Objects.requireNonNull(id, "id");
        }
    }
}
