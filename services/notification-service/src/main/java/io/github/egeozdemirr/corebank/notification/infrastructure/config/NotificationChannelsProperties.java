package io.github.egeozdemirr.corebank.notification.infrastructure.config;

import io.github.egeozdemirr.corebank.notification.domain.notification.Channel;
import io.github.egeozdemirr.corebank.notification.domain.notification.NotificationTemplate;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The channels each message goes out on, keyed by template ({@code transfer-sent}, {@code transfer-received},
 * {@code transfer-failed}, {@code transfer-reversal-credited}, {@code transfer-reversal-debited}). A template left out,
 * or given no channels, is not sent.
 *
 * @param channels channels per template
 */
@ConfigurationProperties("corebank.notification")
public record NotificationChannelsProperties(Map<NotificationTemplate, Set<Channel>> channels) {

    public NotificationChannelsProperties {
        channels = channels == null ? Map.of() : Map.copyOf(channels);
    }
}
