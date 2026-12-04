package io.github.egeozdemirr.corebank.notification.domain.notification;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;

/**
 * Identity of one notification. It is derived from the event, template and channel, so a notification sent again
 * after a failed attempt keeps its id and a real provider could drop the second copy.
 */
public record NotificationId(UUID value) {

    public NotificationId {
        Objects.requireNonNull(value, "value");
    }

    public static NotificationId derive(UUID eventId, NotificationTemplate template, Channel channel) {
        String name = eventId + "/" + template + "/" + channel;
        return new NotificationId(UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)));
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
