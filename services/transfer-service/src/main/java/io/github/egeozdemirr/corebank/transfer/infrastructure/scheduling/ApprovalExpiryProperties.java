package io.github.egeozdemirr.corebank.transfer.infrastructure.scheduling;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The approval expiry job (ADR-0008). Its cron expression and lock duration are read by the annotations of
 * {@link ApprovalExpiryJob} from the same keys.
 *
 * @param batchSize transfers read per query; each one still expires in its own transaction
 */
@ConfigurationProperties("corebank.transfer.jobs.approval-expiry")
public record ApprovalExpiryProperties(int batchSize) {

    public ApprovalExpiryProperties {
        if (batchSize <= 0) {
            throw new IllegalArgumentException("corebank.transfer.jobs.approval-expiry.batch-size must be positive");
        }
    }
}
