package io.github.egeozdemirr.corebank.openbanking.application.port;

import io.github.egeozdemirr.corebank.openbanking.application.InformationResource;

/** Counts account information reads; no id reaches the metrics (ADR-0026). */
public interface InformationReadMetrics {

    void count(InformationResource resource, String outcome);
}
