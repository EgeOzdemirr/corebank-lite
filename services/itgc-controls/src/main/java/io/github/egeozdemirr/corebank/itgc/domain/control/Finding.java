package io.github.egeozdemirr.corebank.itgc.domain.control;

import java.util.Objects;

/**
 * One breach a control found: its kind, whom or what it is about, and the matter, such as the two roles. The same
 * breach found again by a later run is equal in all three, which is how a finding is followed from run to run.
 */
public record Finding(String code, Subject subject, String matter) {

    public Finding {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(matter, "matter");
    }
}
