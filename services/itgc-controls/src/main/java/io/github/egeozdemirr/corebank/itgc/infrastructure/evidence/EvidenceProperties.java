package io.github.egeozdemirr.corebank.itgc.infrastructure.evidence;

import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * How the events the controls test are read (ADR-0010, ADR-0033).
 *
 * @param deadLetterTopic   where events go that are not what their contract says
 * @param initialBackoff    wait after the first failed attempt to store an event
 * @param backoffMultiplier factor applied to the wait after every further failure
 * @param maxBackoff        longest wait between two attempts; well below the consumer's max.poll.interval.ms
 * @param readWithin        how long a control waits for the events its topics hold when it starts
 */
@ConfigurationProperties("corebank.itgc.evidence")
record EvidenceProperties(String deadLetterTopic, Duration initialBackoff, int backoffMultiplier, Duration maxBackoff,
                          Duration readWithin) {

    EvidenceProperties {
        Objects.requireNonNull(deadLetterTopic, "deadLetterTopic");
        Objects.requireNonNull(initialBackoff, "initialBackoff");
        Objects.requireNonNull(maxBackoff, "maxBackoff");
        Objects.requireNonNull(readWithin, "readWithin");
    }
}
