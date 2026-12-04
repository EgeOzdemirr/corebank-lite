package io.github.egeozdemirr.corebank.account.application;

import io.github.egeozdemirr.corebank.account.application.port.LedgerReader;
import io.github.egeozdemirr.corebank.account.domain.exception.PostingAlreadyReversedException;
import io.github.egeozdemirr.corebank.account.domain.exception.PostingConflictException;
import io.github.egeozdemirr.corebank.account.domain.exception.PostingNotFoundException;
import io.github.egeozdemirr.corebank.account.domain.ledger.Posting;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Moves a transfer's money back with a compensating REVERSAL posting (ADR-0009). Idempotent on the reversal id like
 * {@link PostTransferService}; a posting is reversed at most once, which the database enforces too. The reversal obeys
 * the same rules as any posting: both accounts must be active and the credited account of the transfer must still hold
 * the money. Nothing calls this automatically yet; the reversal API with maker-checker comes in roadmap week 4.
 */
@Service
public class ReverseTransferService {

    private final LedgerPostingService ledgerPostingService;
    private final LedgerReader ledgerReader;
    private final Clock clock;

    public ReverseTransferService(LedgerPostingService ledgerPostingService, LedgerReader ledgerReader, Clock clock) {
        this.ledgerPostingService = ledgerPostingService;
        this.ledgerReader = ledgerReader;
        this.clock = clock;
    }

    /**
     * A repeated request gets the original result. If the reversal id is new but the posting was already reversed
     * under another id, or the id belongs to a different posting, the request is refused and changes nothing.
     */
    @Transactional
    public ReverseTransferResult reverse(ReverseTransferCommand command) {
        Posting original = ledgerReader.findPosting(command.originalPostingId())
                .orElseThrow(() -> new PostingNotFoundException(command.originalPostingId()));
        Posting requested = original.reversedAs(command.reversalPostingId(), clock.instant());
        if (ledgerPostingService.post(requested) == PostingOutcome.POSTED) {
            return new ReverseTransferResult(requested.id(), original.id(), requested.postedAt(), false);
        }
        Posting recorded = ledgerReader.findPosting(requested.id())
                .orElseThrow(() -> new PostingAlreadyReversedException(original.id()));
        if (!recorded.describesSameMovementAs(requested)) {
            throw new PostingConflictException(requested.id());
        }
        return new ReverseTransferResult(recorded.id(), original.id(), recorded.postedAt(), true);
    }
}
