package io.github.egeozdemirr.corebank.itgc.domain.control;

import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/** An IT general control as the audit plan names it, such as ITGC-SOD-01. */
public record ControlId(String value) {

    private static final Pattern FORMAT = Pattern.compile("ITGC-[A-Z]{2,3}-[0-9]{2}");
    private static final String SYSTEM_ACTOR_PREFIX = "system:";

    public ControlId {
        Objects.requireNonNull(value, "value");
        if (!FORMAT.matcher(value).matches()) {
            throw new IllegalArgumentException("not a control id: " + value);
        }
    }

    /** The control's scheduled job, such as itgc-sod-01: its lock and its metrics carry this name. */
    public String jobName() {
        return value.toLowerCase(Locale.ROOT);
    }

    /** Who ran the control, as its events name it (ADR-0008). */
    public String systemActor() {
        return SYSTEM_ACTOR_PREFIX + jobName();
    }

    @Override
    public String toString() {
        return value;
    }
}
