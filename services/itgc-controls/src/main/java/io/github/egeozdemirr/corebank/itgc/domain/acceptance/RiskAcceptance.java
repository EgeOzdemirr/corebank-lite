package io.github.egeozdemirr.corebank.itgc.domain.acceptance;

import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * A risk its owner accepts for a while: the findings of one kind that one control makes, for a reason, with what
 * compensates them. Each field is required; an acceptance nobody owns or that never ends would be a silent exception.
 */
public record RiskAcceptance(String id, ControlId control, String findingCode, String scope, String owner,
                             String rationale, Set<CompensatingControl> compensatingControls,
                             AcceptancePeriod period) {

    private static final Pattern ID = Pattern.compile("RA-[0-9]{4}-[0-9]{3}");

    public RiskAcceptance {
        Objects.requireNonNull(control, "control");
        Objects.requireNonNull(period, "period");
        if (id == null || !ID.matcher(id).matches()) {
            throw new IllegalArgumentException("a risk acceptance needs an id such as RA-2026-001: " + id);
        }
        if (Stream.of(findingCode, scope, owner, rationale).anyMatch(text -> text == null || text.isBlank())) {
            throw new IllegalArgumentException(id + " needs a finding, a scope, an owner and a rationale");
        }
        if (compensatingControls == null || compensatingControls.isEmpty()) {
            throw new IllegalArgumentException(id + " needs compensating controls");
        }
        compensatingControls = Set.copyOf(compensatingControls);
    }

    boolean isInForceOn(LocalDate day) {
        return period.stateOn(day) == AcceptanceState.IN_FORCE;
    }

    boolean isAbout(ControlId tested, Finding finding) {
        return control.equals(tested) && findingCode.equals(finding.code());
    }

    /** Whether everything a run can verify about the finding holds. */
    boolean isCompensatedBy(Set<CompensatingControl> holding) {
        Set<CompensatingControl> needed = EnumSet.copyOf(compensatingControls);
        needed.removeIf(compensating -> !compensating.isVerified());
        return holding.containsAll(needed);
    }
}
