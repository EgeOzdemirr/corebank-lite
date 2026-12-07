package io.github.egeozdemirr.corebank.transfer.infrastructure.config;

import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Reversal rules from configuration (ADR-0016).
 *
 * @param window how long after its posting a transfer may still be reversed; the last instant still counts
 */
@ConfigurationProperties("corebank.transfer.reversal")
public record ReversalProperties(Duration window) {

    public ReversalProperties {
        Objects.requireNonNull(window, "window");
    }
}
