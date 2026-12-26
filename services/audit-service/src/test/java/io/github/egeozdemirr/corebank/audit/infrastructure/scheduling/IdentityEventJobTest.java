package io.github.egeozdemirr.corebank.audit.infrastructure.scheduling;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.egeozdemirr.corebank.audit.application.CollectIdentityEventsService;
import io.github.egeozdemirr.corebank.audit.domain.identity.IdentityEventSource;
import io.github.egeozdemirr.corebank.jobs.ScheduledJobMetrics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The run must fail, not only log, when Keycloak does not record: the alarm on failing jobs reports it. */
class IdentityEventJobTest {

    private final CollectIdentityEventsService collection = mock();
    private final ScheduledJobMetrics jobMetrics = mock();
    private final IdentityEventJob job = new IdentityEventJob(collection, jobMetrics);

    @BeforeEach
    void runTheWork() {
        doAnswer(call -> {
            call.getArgument(1, Runnable.class).run();
            return null;
        }).when(jobMetrics).run(eq("identity-events"), any());
    }

    @Test
    void bothListsAreCollected() {
        when(collection.collect(any())).thenReturn(true);

        assertThatCode(job::collect).doesNotThrowAnyException();

        verify(collection).collect(IdentityEventSource.USERS);
        verify(collection).collect(IdentityEventSource.ADMINISTRATION);
    }

    @Test
    void aListThatIsNotRecorded_failsTheRun_afterTheOtherWasCollected() {
        when(collection.collect(IdentityEventSource.ADMINISTRATION)).thenReturn(true);

        assertThatThrownBy(job::collect).isInstanceOf(IllegalStateException.class);

        verify(collection).collect(IdentityEventSource.ADMINISTRATION);
    }
}
