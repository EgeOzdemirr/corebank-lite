package io.github.egeozdemirr.corebank.openbanking.application;

import io.github.egeozdemirr.corebank.openbanking.application.port.InformationReadMetrics;
import io.github.egeozdemirr.corebank.openbanking.application.port.InformationReadPublisher;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stores the event of an account information read in a short transaction of its own (ADR-0007, ADR-0026). A read whose
 * event cannot be stored must not be answered, so a failure here reaches the caller.
 */
@Service
public class InformationReadRecorder {

    private final InformationReadPublisher publisher;
    private final InformationReadMetrics metrics;
    private final Clock clock;

    public InformationReadRecorder(InformationReadPublisher publisher, InformationReadMetrics metrics, Clock clock) {
        this.publisher = publisher;
        this.metrics = metrics;
        this.clock = clock;
    }

    @Transactional
    public void record(InformationRead read, String outcome) {
        publisher.publish(read, outcome, clock.instant());
        metrics.count(read.resource(), outcome);
    }
}
