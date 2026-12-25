package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.retention.AlertTriage;
import java.util.List;

/** This service's record of every decision about an alert outside a case, append-only. */
public interface AlertTriages {

    /** Adds it, unless the same event is on record. */
    void add(AlertTriage triage);

    List<AlertTriage> all();
}
