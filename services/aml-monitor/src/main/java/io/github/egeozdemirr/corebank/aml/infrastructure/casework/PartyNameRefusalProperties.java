package io.github.egeozdemirr.corebank.aml.infrastructure.casework;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * When refused notes look like somebody trying names (ADR-0034).
 *
 * @param window    how long a refusal counts
 * @param alertFrom how many of one person's within the window fire the alarm
 */
@ConfigurationProperties("corebank.aml.party-name-refusals")
public record PartyNameRefusalProperties(Duration window, int alertFrom) {

    public PartyNameRefusalProperties {
        if (window == null || !window.isPositive()) {
            throw new IllegalArgumentException("corebank.aml.party-name-refusals.window must be positive");
        }
        if (alertFrom <= 0) {
            throw new IllegalArgumentException("corebank.aml.party-name-refusals.alert-from must be positive");
        }
    }
}
