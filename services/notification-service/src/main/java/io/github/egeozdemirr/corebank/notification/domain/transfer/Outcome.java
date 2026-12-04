package io.github.egeozdemirr.corebank.notification.domain.transfer;

import io.github.egeozdemirr.corebank.notification.domain.transfer.InvalidTransferOutcomeException.Violation;
import java.util.regex.Pattern;

/** How a transfer ended: posted, or failed with a stable reason code. */
public sealed interface Outcome {

    /** Both ledger legs were posted; the money moved. */
    record Posted() implements Outcome {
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
