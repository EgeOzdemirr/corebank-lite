package io.github.egeozdemirr.corebank.aml.infrastructure.whitelist;

import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The sanctions whitelist's limits (ADR-0031).
 *
 * @param maximumValidityDays the longest an analyst may ask an entry to apply for
 * @param noteRetention       how long an entry's note is kept once the entry has ended (ADR-0030)
 */
@ConfigurationProperties("corebank.aml.whitelist")
public record WhitelistProperties(int maximumValidityDays, Duration noteRetention) {

    public WhitelistProperties {
        Objects.requireNonNull(noteRetention, "noteRetention");
    }
}
