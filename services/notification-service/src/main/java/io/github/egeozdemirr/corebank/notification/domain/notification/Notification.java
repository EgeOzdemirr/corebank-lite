package io.github.egeozdemirr.corebank.notification.domain.notification;

import io.github.egeozdemirr.corebank.notification.domain.transfer.AccountId;
import io.github.egeozdemirr.corebank.notification.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.notification.domain.transfer.TransferOutcome;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

/**
 * The record that a notification was sent: who it was for (an account, not an address), what and how. The address
 * and the text are not part of it; they exist only while the message is handed to its sender.
 */
public record Notification(NotificationId id, UUID eventId, TransferId transferId, NotificationTemplate template,
                           Channel channel, RecipientRole recipientRole, AccountId recipientAccount, Instant sentAt) {

    public Notification {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(transferId, "transferId");
        Objects.requireNonNull(template, "template");
        Objects.requireNonNull(channel, "channel");
        Objects.requireNonNull(recipientRole, "recipientRole");
        Objects.requireNonNull(recipientAccount, "recipientAccount");
        sentAt = Objects.requireNonNull(sentAt, "sentAt").truncatedTo(ChronoUnit.MICROS);
    }

    public static Notification of(TransferOutcome outcome, NotificationTemplate template, Channel channel,
                                  Instant sentAt) {
        RecipientRole role = template.recipientRole();
        return new Notification(NotificationId.derive(outcome.eventId(), template, channel), outcome.eventId(),
                outcome.transferId(), template, channel, role, role.partyOf(outcome).accountId(), sentAt);
    }
}
