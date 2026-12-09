package io.github.egeozdemirr.corebank.openbanking.infrastructure.scheduling;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Runs the outbox library's relay and cleanup. Neither needs a cluster-wide lock: the relay claims its rows with SKIP
 * LOCKED (ADR-0007) and deleting published rows twice deletes nothing more.
 */
@Configuration
@EnableScheduling
class SchedulingConfig {
}
