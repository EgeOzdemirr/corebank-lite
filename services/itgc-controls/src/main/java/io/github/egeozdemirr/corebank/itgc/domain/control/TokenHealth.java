package io.github.egeozdemirr.corebank.itgc.domain.control;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * How long a control can still read its source: the day its token expires is the day the control goes blind.
 *
 * @param expiresAt empty if the source names no expiry
 */
public record TokenHealth(Subject source, Optional<Instant> expiresAt) {

    private static final String SOURCE_TOKEN = "SOURCE_TOKEN";

    public TokenHealth {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(expiresAt, "expiresAt");
    }

    /** What to do about the token, or empty while there is nothing to do. */
    public Optional<Warning> warning(Instant now, Duration warnBefore) {
        if (expiresAt.isEmpty()) {
            return Optional.of(Warning.NO_EXPIRY_DATE);
        }
        return expiresAt.get().minus(warnBefore).isAfter(now) ? Optional.empty() : Optional.of(Warning.EXPIRES_SOON);
    }

    /** The token's line in the run's report. */
    public List<EvidenceLine> asEvidence(Instant now, Duration warnBefore) {
        Map<String, String> facts = Map.of(
                "expiresAt", expiresAt.map(Instant::toString).orElse(""),
                "warning", warning(now, warnBefore).map(Warning::name).orElse(""));
        return List.of(new EvidenceLine(SOURCE_TOKEN, new ExaminedItem(source, facts)));
    }

    public enum Warning {
        /** Replace it now: once it has expired the control gives no verdict. */
        EXPIRES_SOON,
        /** Nobody will be warned, and a leaked token would work for good. */
        NO_EXPIRY_DATE
    }
}
