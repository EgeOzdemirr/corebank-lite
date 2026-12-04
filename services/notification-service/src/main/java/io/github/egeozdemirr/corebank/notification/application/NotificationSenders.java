package io.github.egeozdemirr.corebank.notification.application;

import io.github.egeozdemirr.corebank.notification.application.port.NotificationSender;
import io.github.egeozdemirr.corebank.notification.domain.notification.Channel;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * One sender per channel. Built at startup, so a configured channel without a sender fails the start, not a message.
 */
public record NotificationSenders(Map<Channel, NotificationSender> byChannel) {

    public NotificationSenders {
        byChannel = Map.copyOf(byChannel);
    }

    /** Refuses two senders for one channel, and a policy channel nobody can send on. */
    public static NotificationSenders of(List<NotificationSender> senders, NotificationPolicy policy) {
        NotificationSenders registry = new NotificationSenders(senders.stream()
                .collect(Collectors.toMap(NotificationSender::channel, Function.identity())));
        policy.channels().values().stream().flatMap(Set::stream)
                .filter(channel -> !registry.byChannel().containsKey(channel))
                .findFirst()
                .ifPresent(channel -> {
                    throw new IllegalStateException("No sender for configured channel " + channel);
                });
        return registry;
    }

    public NotificationSender senderFor(Channel channel) {
        NotificationSender sender = byChannel.get(channel);
        if (sender == null) {
            throw new IllegalStateException("No sender for channel " + channel);
        }
        return sender;
    }
}
