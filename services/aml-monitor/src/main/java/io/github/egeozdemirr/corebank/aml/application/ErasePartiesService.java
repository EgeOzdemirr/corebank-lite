package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.casework.PartyRetention;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Erases kept parties whose retention period has ended (ADR-0030). The period starts when the last alert on the
 * transfer is decided. It is worked out here from the decisions rather than written when a case closes, because
 * parties may be kept after that, and another alert may name the same transfer.
 */
@Service
public class ErasePartiesService {

    private final AlertParties alertParties;
    private final PartyRetention retention;
    private final Clock clock;

    public ErasePartiesService(AlertParties alertParties, PartyRetention retention, Clock clock) {
        this.alertParties = alertParties;
        this.retention = retention;
        this.clock = clock;
    }

    /** @return how many transfers' parties got a time, or a later one */
    @Transactional
    public int scheduleDecided() {
        return alertParties.scheduleErasure(retention);
    }

    /** @return how many transfers' parties were erased */
    @Transactional
    public int eraseDue(int batchSize) {
        return alertParties.eraseDue(clock.instant(), batchSize);
    }
}
