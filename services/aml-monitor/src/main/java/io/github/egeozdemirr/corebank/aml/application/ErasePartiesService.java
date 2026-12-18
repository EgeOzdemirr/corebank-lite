package io.github.egeozdemirr.corebank.aml.application;

import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Erases kept parties whose retention period has ended (ADR-0030). The erase-after time comes from the case that
 * closes them (a later step); until then nothing is due and nothing is erased.
 */
@Service
public class ErasePartiesService {

    private final AlertParties alertParties;
    private final Clock clock;

    public ErasePartiesService(AlertParties alertParties, Clock clock) {
        this.alertParties = alertParties;
        this.clock = clock;
    }

    /** @return how many transfers' parties were erased */
    @Transactional
    public int eraseDue(int batchSize) {
        return alertParties.eraseDue(clock.instant(), batchSize);
    }
}
