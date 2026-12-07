package io.github.egeozdemirr.corebank.transfer.application;

import io.github.egeozdemirr.corebank.transfer.application.port.ReversalReader;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversal;
import java.time.Clock;
import org.springframework.stereotype.Service;

/**
 * Asks to reverse a posted transfer (ADR-0016). The request always waits for a checker, whatever the amount; nothing
 * moves until one approves it.
 */
@Service
public class RequestReversalService {

    private final ReversalRecorder recorder;
    private final ReversalReader reversalReader;
    private final Clock clock;

    public RequestReversalService(ReversalRecorder recorder, ReversalReader reversalReader, Clock clock) {
        this.recorder = recorder;
        this.reversalReader = reversalReader;
        this.clock = clock;
    }

    /**
     * A key that already created a reversal is reported with that reversal even if the idempotency store was
     * bypassed, before any other rule: a repeated request should point to its first result, not fail on it (for
     * example as "already active"). The database's unique index catches two such requests running at once.
     */
    public TransferReversal request(RequestReversalCommand command) {
        reversalReader.findByIdempotencyKey(command.requester(), command.idempotencyKey()).ifPresent(existing -> {
            throw alreadyUsed(existing, null);
        });
        try {
            return recorder.recordRequest(command, clock.instant());
        } catch (DuplicateIdempotencyKeyException duplicate) {
            TransferReversal existing = reversalReader.findByIdempotencyKey(command.requester(),
                    command.idempotencyKey()).orElseThrow(() -> duplicate);
            throw alreadyUsed(existing, duplicate);
        }
    }

    private static ReversalIdempotencyKeyAlreadyUsedException alreadyUsed(TransferReversal existing,
                                                                         Throwable cause) {
        return new ReversalIdempotencyKeyAlreadyUsedException(existing.transferId(), existing.id(), cause);
    }
}
