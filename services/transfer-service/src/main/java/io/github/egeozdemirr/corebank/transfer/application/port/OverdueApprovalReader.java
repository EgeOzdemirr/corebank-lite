package io.github.egeozdemirr.corebank.transfer.application.port;

import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/** Finds transfers still waiting for a checker although the business day of their request is over. */
public interface OverdueApprovalReader {

    /**
     * At most {@code limit} PENDING_APPROVAL transfers requested on a business day before {@code today}, oldest first.
     */
    List<OverdueApproval> findRequestedBefore(LocalDate today, int limit);

    /** {@code correlationId}: of the creating request, or a new one for transfers stored before it was kept. */
    record OverdueApproval(TransferId transferId, String correlationId) {

        public OverdueApproval {
            Objects.requireNonNull(transferId, "transferId");
            Objects.requireNonNull(correlationId, "correlationId");
        }
    }
}
