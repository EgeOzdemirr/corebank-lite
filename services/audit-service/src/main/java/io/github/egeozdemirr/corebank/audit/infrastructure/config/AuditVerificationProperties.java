package io.github.egeozdemirr.corebank.audit.infrastructure.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Chain verification (ADR-0011).
 *
 * @param pageSize records read from the database at a time while the chain is walked
 */
@ConfigurationProperties("corebank.audit.verification")
public record AuditVerificationProperties(int pageSize) {

    public AuditVerificationProperties {
        if (pageSize <= 0) {
            throw new IllegalArgumentException("corebank.audit.verification.page-size must be positive");
        }
    }
}
