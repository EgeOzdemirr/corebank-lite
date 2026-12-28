package io.github.egeozdemirr.corebank.audit.infrastructure.scheduling;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import io.github.egeozdemirr.corebank.audit.application.BuildSubjectIndexService;
import io.github.egeozdemirr.corebank.jobs.ScheduledJobMetrics;
import org.junit.jupiter.api.Test;

class SubjectIndexJobTest {

    private final BuildSubjectIndexService service = mock();
    private final ScheduledJobMetrics jobMetrics = mock();

    /** Through the job's metrics, so an index that cannot be built raises the alarm on failing jobs. */
    @Test
    void theBuild_runsAsAMonitoredJob() {
        doAnswer(call -> {
            call.getArgument(1, Runnable.class).run();
            return null;
        }).when(jobMetrics).run(eq("audit-subject-index"), any());

        new SubjectIndexJob(service, jobMetrics).build();

        verify(jobMetrics).requireMonitored("audit-subject-index");
        verify(service).build();
    }
}
