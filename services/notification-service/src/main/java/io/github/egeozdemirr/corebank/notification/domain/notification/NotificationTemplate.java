package io.github.egeozdemirr.corebank.notification.domain.notification;

import io.github.egeozdemirr.corebank.notification.domain.transfer.Outcome;
import io.github.egeozdemirr.corebank.notification.domain.transfer.TransferOutcome;
import java.util.List;

/**
 * The customer messages about a transfer. Texts show masked IBANs, the amount and the transfer id; never a name, a
 * full IBAN, or why a transfer was reversed, because the transfer outcome does not hold them.
 */
public enum NotificationTemplate {

    /** To the sender, once the money left their account. */
    TRANSFER_SENT(RecipientRole.SENDER) {
        @Override
        public String render(TransferOutcome outcome) {
            return outcome.source().iban() + " hesabınızdan " + outcome.target().iban() + " hesabına "
                    + outcome.amount() + " gönderildi. İşlem no: " + outcome.transferId();
        }
    },

    /** To the beneficiary, once the money arrived. */
    TRANSFER_RECEIVED(RecipientRole.BENEFICIARY) {
        @Override
        public String render(TransferOutcome outcome) {
            return outcome.target().iban() + " hesabınıza " + outcome.amount() + " geldi. Gönderen hesap: "
                    + outcome.source().iban() + ". İşlem no: " + outcome.transferId();
        }
    },

    /** To the sender, when the transfer did not happen. The beneficiary is not told of a transfer that never came. */
    TRANSFER_FAILED(RecipientRole.SENDER) {
        @Override
        public String render(TransferOutcome outcome) {
            if (!(outcome.outcome() instanceof Outcome.Failed failed)) {
                throw new IllegalArgumentException("Only a failed transfer has a failure message");
            }
            return outcome.source().iban() + " hesabınızdan " + outcome.target().iban() + " hesabına "
                    + outcome.amount() + " tutarındaki transfer gerçekleşmedi (" + failed.failureCode()
                    + "). İşlem no: " + outcome.transferId();
        }
    },

    /** To the sender of a reversed transfer, once the money is back on their account. No reason is given. */
    TRANSFER_REVERSAL_CREDITED(RecipientRole.SENDER) {
        @Override
        public String render(TransferOutcome outcome) {
            return outcome.source().iban() + " hesabınızdan " + outcome.target().iban() + " hesabına gönderilen "
                    + outcome.amount() + " iade edildi ve hesabınıza geri yatırıldı. İşlem no: "
                    + outcome.transferId();
        }
    },

    /** To the beneficiary of a reversed transfer, once the money left their account again. No reason is given. */
    TRANSFER_REVERSAL_DEBITED(RecipientRole.BENEFICIARY) {
        @Override
        public String render(TransferOutcome outcome) {
            return outcome.target().iban() + " hesabınıza " + outcome.source().iban() + " hesabından gelen "
                    + outcome.amount() + " iade edildi ve hesabınızdan geri alındı. İşlem no: "
                    + outcome.transferId();
        }
    };

    private final RecipientRole recipientRole;

    NotificationTemplate(RecipientRole recipientRole) {
        this.recipientRole = recipientRole;
    }

    public RecipientRole recipientRole() {
        return recipientRole;
    }

    public abstract String render(TransferOutcome outcome);

    /** The messages a transfer outcome calls for. */
    public static List<NotificationTemplate> forOutcome(Outcome outcome) {
        return switch (outcome) {
            case Outcome.Posted posted -> List.of(TRANSFER_SENT, TRANSFER_RECEIVED);
            case Outcome.Failed failed -> List.of(TRANSFER_FAILED);
            case Outcome.Reversed reversed -> List.of(TRANSFER_REVERSAL_CREDITED, TRANSFER_REVERSAL_DEBITED);
        };
    }
}
