package io.github.egeozdemirr.corebank.notification.infrastructure.config;

import io.github.egeozdemirr.corebank.notification.application.NotificationPolicy;
import io.github.egeozdemirr.corebank.notification.application.NotificationSenders;
import io.github.egeozdemirr.corebank.notification.application.port.NotificationSender;
import java.time.Clock;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(NotificationChannelsProperties.class)
class ApplicationConfig {

    /**
     * Services ask the clock for "now" so tests can fix time; all timestamps are UTC. It ticks in microseconds because
     * PostgreSQL stores no finer digits, so a timestamp equals its stored copy.
     */
    @Bean
    Clock clock() {
        return Clock.tick(Clock.systemUTC(), Duration.of(1, ChronoUnit.MICROS));
    }

    @Bean
    NotificationPolicy notificationPolicy(NotificationChannelsProperties properties) {
        return new NotificationPolicy(properties.channels());
    }

    /** Startup fails if a configured channel has no sender, rather than the first message on it. */
    @Bean
    NotificationSenders notificationSenders(List<NotificationSender> senders, NotificationPolicy policy) {
        return NotificationSenders.of(senders, policy);
    }
}
