package io.github.egeozdemirr.corebank.openbanking.application;

import io.github.egeozdemirr.corebank.openbanking.domain.payment.FailureReason;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.TransferId;
import java.util.Objects;

/** transfer-service's definite answer to a payment: the transfer it created, or the code it refused with. */
public sealed interface TransferOutcome {

    record Created(TransferId transferId) implements TransferOutcome {

        public Created {
            Objects.requireNonNull(transferId, "transferId");
        }
    }

    record Refused(FailureReason reason) implements TransferOutcome {

        public Refused {
            Objects.requireNonNull(reason, "reason");
        }
    }
}
