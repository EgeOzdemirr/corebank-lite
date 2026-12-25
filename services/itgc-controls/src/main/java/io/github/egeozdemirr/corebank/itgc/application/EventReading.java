package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventSource;

/** Whether this service has read what the source holds. */
public interface EventReading {

    /**
     * Returns once every event the source held when asked has been read.
     *
     * @throws io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException if that takes too long, or
     *                                                                                       Kafka does not say
     */
    void requireReadToTheEnd(EventSource source);
}
