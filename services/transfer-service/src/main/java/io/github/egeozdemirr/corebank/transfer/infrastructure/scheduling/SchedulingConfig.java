package io.github.egeozdemirr.corebank.transfer.infrastructure.scheduling;

import io.github.egeozdemirr.corebank.transfer.application.PostingRecoveryPolicy;
import io.github.egeozdemirr.corebank.transfer.application.RecoveryBackoff;
import io.github.egeozdemirr.corebank.transfer.infrastructure.grpc.AccountServiceProperties;
import java.time.Duration;
import javax.sql.DataSource;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import net.javacrumbs.shedlock.spring.annotation.EnableSchedulerLock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Scheduled jobs. Jobs that must run once per cluster, not once per instance, take a ShedLock lock in the service's
 * own database (ADR-0008); the outbox relay needs none, its rows are claimed with SKIP LOCKED (ADR-0007).
 */
@Configuration
@EnableScheduling
@EnableSchedulerLock(defaultLockAtMostFor = "10m")
@EnableConfigurationProperties({ApprovalExpiryProperties.class, PostingRecoveryProperties.class})
class SchedulingConfig {

    /** Lock times come from the database clock, so instances with drifting clocks still agree on them. */
    @Bean
    LockProvider lockProvider(DataSource dataSource) {
        return new JdbcTemplateLockProvider(JdbcTemplateLockProvider.Configuration.builder()
                .withJdbcTemplate(new JdbcTemplate(dataSource))
                .usingDbTime()
                .build());
    }

    /**
     * Startup fails if the recovery could post while the request's own attempt is still running, or if a full run (a
     * batch of transfers, then a batch of reversals) of posting budgets could outlast the job's lock (ADR-0005).
     */
    @Bean
    PostingRecoveryPolicy postingRecoveryPolicy(PostingRecoveryProperties recovery,
                                                AccountServiceProperties accountService) {
        Duration postingBudget = accountService.postingBudget();
        if (recovery.grace().compareTo(postingBudget) <= 0) {
            throw new IllegalStateException("corebank.transfer.jobs.posting-recovery.grace must exceed the posting "
                    + "budget " + postingBudget);
        }
        Duration fullRun = postingBudget.multipliedBy((long) recovery.batchSize() * PostingRecoveryJob.ROUNDS_PER_RUN);
        if (recovery.lockAtMostFor().compareTo(fullRun) <= 0) {
            throw new IllegalStateException("corebank.transfer.jobs.posting-recovery.lock-at-most-for must exceed "
                    + PostingRecoveryJob.ROUNDS_PER_RUN + " x batch-size times the posting budget " + postingBudget);
        }
        return new PostingRecoveryPolicy(recovery.grace(), recovery.batchSize(), recovery.maxAttempts(),
                new RecoveryBackoff(recovery.initialBackoff(), recovery.backoffMultiplier(), recovery.maxBackoff()));
    }
}
