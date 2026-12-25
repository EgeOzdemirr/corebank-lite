package io.github.egeozdemirr.corebank.itgc.infrastructure.retention;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * How long the monitoring has to keep what (ADR-0034); {@link io.github.egeozdemirr.corebank.itgc.domain.retention
 * .RetentionPolicy} says what each period is for and refuses one that is missing.
 */
@ConfigurationProperties("corebank.itgc.retention")
record RetentionProperties(Duration record, Duration falsePositiveParties, Duration grace) { }
