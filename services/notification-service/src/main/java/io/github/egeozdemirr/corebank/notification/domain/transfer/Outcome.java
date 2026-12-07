package io.github.egeozdemirr.corebank.notification.domain.transfer;

import io.github.egeozdemirr.corebank.notification.domain.transfer.InvalidTransferOutcomeException.Violation;
import java.util.regex.Pattern;

/** How a transfer ended: posted, failed with a stable reason code, or reversed after it was posted. */
public sealed interface Outcome {

    /** Both ledger legs were posted; the money moved. */
    record Posted() implements Outcome {
    }

    /**
     * A posted transfer was reversed: its full amount went back from the beneficiary to the sender (ADR-0016).
     *
     * <p>Deliberately empty. The reversal event also carries its reason code and the staff who requested and approved
     * it; none of that may reach the customer (tipping-off, the logic of MASAK's disclosure ban), so it is not even
     * read. What this outcome does not hold, no message can show.
     */
    record Reversed() implements Outcome {
    }

    /**
     * The transfer failed; nothing moved. The code is an open set (the event contract says so): an unknown code is a
     * generic failure, never an invalid event.
     */
    record Failed(String failureCode) implements Outcome {

        private static final Pattern CODE = Pattern.compile("[A-Z][A-Z0-9_]*");

        public Failed {
            if (failureCode == null) {
                throw new InvalidTransferOutcomeException(Violation.MISSING_FIELD, "failureCode");
            }
            if (!CODE.matcher(failureCode).matches()) {
                throw new InvalidTransferOutcomeException(Violation.INVALID_FIELD, "failureCode");
            }
        }
    }
}
