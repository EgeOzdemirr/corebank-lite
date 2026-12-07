package io.github.egeozdemirr.corebank.transfer.infrastructure.monitoring;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Limits of the alarms on work only a person can finish (ADR-0018).
 *
 * @param reversalApprovalAlertAfter how long a reversal may wait for a checker before CorebankReversalAwaitingApproval
 *                                   fires; reversals never expire (ADR-0016), so without it a forgotten request would
 *                                   wait forever
 */
@ConfigurationProperties("corebank.monitoring")
public record ManualWorkMonitoringProperties(Duration reversalApprovalAlertAfter) {

    public ManualWorkMonitoringProperties {
        if (reversalApprovalAlertAfter == null || reversalApprovalAlertAfter.isNegative()
                || reversalApprovalAlertAfter.isZero()) {
            throw new IllegalArgumentException("corebank.monitoring.reversal-approval-alert-after must be positive");
        }
    }
}
