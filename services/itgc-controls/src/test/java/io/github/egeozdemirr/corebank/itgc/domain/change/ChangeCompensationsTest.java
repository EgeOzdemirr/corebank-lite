package io.github.egeozdemirr.corebank.itgc.domain.change;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.itgc.domain.acceptance.CompensatingControl;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The compensating controls are tested for each change, on the commit that was merged. */
class ChangeCompensationsTest {

    private static final Instant MERGED_AT = Instant.parse("2026-12-25T12:00:00Z");
    private static final String BUILD = "build";
    private static final String GATE = "gate";

    private final ChangePolicy policy = new ChangePolicy(1, "main", Set.of("deletion"),
            List.of(new RequiredCheck(BUILD, MERGED_AT)));
    private final ChangeCompensations compensations = new ChangeCompensations(policy, GATE);

    @Test
    void eachControlHoldsForItself() {
        assertThat(holdingWith(BUILD, GATE)).containsExactlyInAnyOrder(CompensatingControl.REQUIRED_CI_CHECKS,
                CompensatingControl.SONARCLOUD_QUALITY_GATE);
        assertThat(holdingWith(BUILD)).containsExactly(CompensatingControl.REQUIRED_CI_CHECKS);
        assertThat(holdingWith(GATE)).containsExactly(CompensatingControl.SONARCLOUD_QUALITY_GATE);
        assertThat(holdingWith()).isEmpty();
    }

    @Test
    void aPushPastEveryPullRequest_isCompensatedByNothing() {
        assertThat(compensations.holdingFor(List.of(new Change("sha", "author", MERGED_AT, Optional.empty()))))
                .isEmpty();
    }

    @Test
    void theQualityGateNeedsItsCheck() {
        assertThatThrownBy(() -> new ChangeCompensations(policy, " ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ChangeCompensations(policy, null)).isInstanceOf(IllegalArgumentException.class);
    }

    private Set<CompensatingControl> holdingWith(String... greenChecks) {
        List<CheckResult> checks = List.of(greenChecks).stream()
                .map(check -> new CheckResult(check, true, MERGED_AT)).toList();
        Change change = new Change("sha", "author", MERGED_AT, Optional.of(
                new MergedPullRequest(1, "author", "head", MERGED_AT, List.of(), checks)));
        return compensations.holdingFor(List.of(change)).get(change.subject());
    }
}
