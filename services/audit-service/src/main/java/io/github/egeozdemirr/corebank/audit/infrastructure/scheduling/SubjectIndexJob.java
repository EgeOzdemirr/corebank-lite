package io.github.egeozdemirr.corebank.audit.infrastructure.scheduling;

import io.github.egeozdemirr.corebank.audit.application.BuildSubjectIndexService;
import io.github.egeozdemirr.corebank.audit.application.SubjectIndexGenerations;
import io.github.egeozdemirr.corebank.jobs.ScheduledJobMetrics;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Builds the subject index when there is none, or none with today's rules and key (ADR-0039); otherwise a run finds
 * nothing to do. A run that stops goes on in the next one. If a lock ever expired under a running build, the second
 * run would fail on the first one's rows, not add them twice.
 */
@Component
class SubjectIndexJob {

    private final BuildSubjectIndexService service;
    private final ScheduledJobMetrics jobMetrics;

    SubjectIndexJob(BuildSubjectIndexService service, ScheduledJobMetrics jobMetrics) {
        this.service = service;
        this.jobMetrics = jobMetrics;
        jobMetrics.requireMonitored(SubjectIndexGenerations.JOB);
    }

    @Scheduled(fixedDelayString = "${corebank.audit.subject-index.interval}",
            initialDelayString = "${corebank.audit.subject-index.initial-delay}")
    @SchedulerLock(name = SubjectIndexGenerations.JOB,
            lockAtMostFor = "${corebank.audit.subject-index.lock-at-most-for}")
    void build() {
        jobMetrics.run(SubjectIndexGenerations.JOB, service::build);
    }
}
