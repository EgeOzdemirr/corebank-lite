package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.operations.AuditIndexCheck;

/** The audit trail's index by subject, compared with the whole chain on every request (ADR-0039). */
public interface AuditSubjectIndex {

    /**
     * @throws io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException if there is no answer, or
     *         no index yet
     */
    AuditIndexCheck verify();
}
