package io.github.egeozdemirr.corebank.notification.application;

import io.github.egeozdemirr.corebank.notification.domain.notification.Channel;
import io.github.egeozdemirr.corebank.notification.domain.notification.NotificationTemplate;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/** The channels each message goes out on. A template without channels is not sent at all. */
public record NotificationPolicy(Map<NotificationTemplate, Set<Channel>> channels) {

    public NotificationPolicy {
        channels = Map.copyOf(channels);
    }

    public Set<Channel> channelsFor(NotificationTemplate template) {
        Set<Channel> configured = channels.getOrDefault(template, Set.of());
        return configured.isEmpty() ? Set.of() : EnumSet.copyOf(configured);
    }
}
