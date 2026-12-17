package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of the detection topology ({@code corebank.aml.detection}).
 *
 * @param deadLetterTopic where invalid events go (ADR-0010)
 * @param deduplicationWindow how long an event id is remembered; longer than the topics keep events (7 days)
 */
@ConfigurationProperties("corebank.aml.detection")
record DetectionProperties(String deadLetterTopic, Duration deduplicationWindow) {

    DetectionProperties {
        if (deadLetterTopic == null || deadLetterTopic.isBlank()) {
            throw new IllegalArgumentException("corebank.aml.detection.dead-letter-topic must be set");
        }
        if (deduplicationWindow == null || deduplicationWindow.isNegative() || deduplicationWindow.isZero()) {
            throw new IllegalArgumentException("corebank.aml.detection.deduplication-window must be positive");
        }
    }
}
