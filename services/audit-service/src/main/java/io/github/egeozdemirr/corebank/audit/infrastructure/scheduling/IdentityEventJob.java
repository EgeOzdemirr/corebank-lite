package io.github.egeozdemirr.corebank.audit.infrastructure.scheduling;

import io.github.egeozdemirr.corebank.audit.application.CollectIdentityEventsService;
import io.github.egeozdemirr.corebank.audit.application.IdentityEventRecorder;
import io.github.egeozdemirr.corebank.audit.domain.identity.IdentityEventSource;
import io.github.egeozdemirr.corebank.jobs.ScheduledJobMetrics;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Brings Keycloak's events into the audit chain (ADR-0035). A run that cannot read them, or finds that Keycloak does
 * not record them, fails, which the alarms on failed and stuck jobs report (ADR-0018). A missed run is caught up by the
 * next.
 */
@Component
class IdentityEventJob {

    private final CollectIdentityEventsService collection;
    private final ScheduledJobMetrics jobMetrics;

    IdentityEventJob(CollectIdentityEventsService collection, ScheduledJobMetrics jobMetrics) {
        this.collection = collection;
        this.jobMetrics = jobMetrics;
        jobMetrics.requireMonitored(IdentityEventRecorder.JOB);
    }

    @Scheduled(fixedDelayString = "${corebank.audit.identity-events.interval}",
            initialDelayString = "${corebank.audit.identity-events.initial-delay}")
    @SchedulerLock(name = IdentityEventRecorder.JOB,
            lockAtMostFor = "${corebank.audit.identity-events.lock-at-most-for}")
    void collect() {
        jobMetrics.run(IdentityEventRecorder.JOB, () -> {
            boolean usersRecorded = collection.collect(IdentityEventSource.USERS);
            boolean administrationRecorded = collection.collect(IdentityEventSource.ADMINISTRATION);
            if (!usersRecorded || !administrationRecorded) {
                throw new IllegalStateException("Keycloak does not record every event the audit trail needs");
            }
        });
    }
}
