package io.github.egeozdemirr.corebank.notification.domain.notification;

import java.util.Objects;

/**
 * A notification handed to its sender: the record plus the address and the text, which only the sender sees.
 * {@code toString} shows the identifiers only, so logging a message by mistake leaks neither address nor text.
 */
public record OutgoingMessage(Notification notification, String address, String body) {

    public OutgoingMessage {
        Objects.requireNonNull(notification, "notification");
        Objects.requireNonNull(address, "address");
        Objects.requireNonNull(body, "body");
    }

    @Override
    public String toString() {
        return "OutgoingMessage[notificationId=" + notification.id() + ", template=" + notification.template()
                + ", channel=" + notification.channel() + ", transferId=" + notification.transferId() + "]";
    }
}
