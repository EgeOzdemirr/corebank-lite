package io.github.egeozdemirr.corebank.transfer.application;

import io.github.egeozdemirr.corebank.transfer.application.port.ActorContext;
import io.github.egeozdemirr.corebank.transfer.application.port.OverdueApprovalReader;
import io.github.egeozdemirr.corebank.transfer.application.port.OverdueApprovalReader.OverdueApproval;
import io.github.egeozdemirr.corebank.transfer.domain.policy.BusinessCalendar;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * Closes every transfer that waited for a checker past the business day of its request (ADR-0008). A checker who
 * comes too late is told so anyway ({@code ApprovalExpiredException}); this sweep makes sure the daily limit is given
 * back and the expiry is published even if nobody comes. Each transfer expires in its own short transaction, as the
 * system actor and under the correlation id of the request that created it.
 */
@Service
public class ExpireOverdueApprovalsService {

    private final OverdueApprovalReader overdueApprovals;
    private final TransferRecorder recorder;
    private final ActorContext actorContext;
    private final BusinessCalendar businessCalendar;
    private final Clock clock;

    public ExpireOverdueApprovalsService(OverdueApprovalReader overdueApprovals, TransferRecorder recorder,
                                         ActorContext actorContext, BusinessCalendar businessCalendar, Clock clock) {
        this.overdueApprovals = overdueApprovals;
        this.recorder = recorder;
        this.actorContext = actorContext;
        this.businessCalendar = businessCalendar;
        this.clock = clock;
    }

    /** Returns how many transfers were expired. */
    public int expireOverdueApprovals(int batchSize) {
        if (batchSize <= 0) {
            throw new IllegalArgumentException("batchSize must be positive: " + batchSize);
        }
        Instant now = clock.instant();
        LocalDate today = businessCalendar.businessDayOf(now);
        int expiredTotal = 0;
        List<OverdueApproval> batch;
        int expiredInBatch;
        do {
            batch = overdueApprovals.findRequestedBefore(today, batchSize);
            expiredInBatch = expireAll(batch, now);
            expiredTotal += expiredInBatch;
            // A batch that expired nothing would come back unchanged; stopping keeps the sweep finite.
        } while (batch.size() == batchSize && expiredInBatch > 0);
        return expiredTotal;
    }

    private int expireAll(List<OverdueApproval> batch, Instant now) {
        int expired = 0;
        for (OverdueApproval candidate : batch) {
            if (expire(candidate, now)) {
                expired++;
            }
        }
        return expired;
    }

    private boolean expire(OverdueApproval candidate, Instant now) {
        return actorContext.runAs(SystemActor.APPROVAL_EXPIRY, candidate.correlationId(),
                () -> recorder.expireIfOverdue(candidate.transferId(), now));
    }
}
