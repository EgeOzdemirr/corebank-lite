package io.github.egeozdemirr.corebank.notification.domain.notification;

import io.github.egeozdemirr.corebank.notification.domain.transfer.Party;
import io.github.egeozdemirr.corebank.notification.domain.transfer.TransferOutcome;

/** Which side of a transfer a notification is for: the holder of the debited or of the credited account. */
public enum RecipientRole {

    SENDER {
        @Override
        public Party partyOf(TransferOutcome outcome) {
            return outcome.source();
        }
    },

    BENEFICIARY {
        @Override
        public Party partyOf(TransferOutcome outcome) {
            return outcome.target();
        }
    };

    public abstract Party partyOf(TransferOutcome outcome);
}
