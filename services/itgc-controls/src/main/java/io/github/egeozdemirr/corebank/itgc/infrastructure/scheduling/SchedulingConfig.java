package io.github.egeozdemirr.corebank.itgc.infrastructure.scheduling;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Turns on scheduled work: the controls ({@link ControlScheduler}) and the outbox's relay and cleanup (ADR-0007). */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class SchedulingConfig {
}
