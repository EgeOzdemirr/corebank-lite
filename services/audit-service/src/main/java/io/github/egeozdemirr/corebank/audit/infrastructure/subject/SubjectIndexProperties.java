package io.github.egeozdemirr.corebank.audit.infrastructure.subject;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * How the subject index is built (ADR-0039).
 *
 * @param pageSize records read and indexed at a time while it is filled
 * @param rebuild  raised by one, it has the index built again; the number of the last rebuild asked for
 */
@ConfigurationProperties("corebank.audit.subject-index")
record SubjectIndexProperties(int pageSize, int rebuild) {

    SubjectIndexProperties {
        if (pageSize <= 0) {
            throw new IllegalArgumentException("corebank.audit.subject-index.page-size must be positive");
        }
        if (rebuild < 0) {
            throw new IllegalArgumentException("corebank.audit.subject-index.rebuild cannot be negative");
        }
    }
}
