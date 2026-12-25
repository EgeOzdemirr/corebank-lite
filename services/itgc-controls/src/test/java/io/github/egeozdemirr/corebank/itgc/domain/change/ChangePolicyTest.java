package io.github.egeozdemirr.corebank.itgc.domain.change;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The policy itself; which changes break it is in SeededViolationsTest, with GitHub's own answers. */
class ChangePolicyTest {

    private static final Instant MERGED_AT = Instant.parse("2026-12-25T12:00:00Z");
    private static final RequiredCheck BUILD = new RequiredCheck("build", MERGED_AT);
    private static final Set<String> RULES = Set.of("pull_request");

    private final ChangePolicy policy = new ChangePolicy(1, "main", RULES, List.of(BUILD));
    private final BranchProtection asDeclared = new BranchProtection(
            List.of(new BranchRule("pull_request", Map.of())), Set.of("build"));

    @Test
    void aCheckCountsFromTheMomentItWasRequired() {
        assertThat(findingsFor(mergedAt(MERGED_AT))).extracting(Finding::code)
                .containsExactly(ChangePolicy.REQUIRED_CHECK_NOT_GREEN);
        assertThat(findingsFor(mergedAt(MERGED_AT.minusSeconds(1)))).isEmpty();
    }

    @Test
    void theSampleShowsWhatWasTested() {
        Examination examination = policy.examine(List.of(mergedAt(MERGED_AT)), asDeclared);

        assertThat(examination.population().items()).singleElement().satisfies(change -> {
            assertThat(change.subject().name()).isEqualTo("#7");
            assertThat(change.facts()).containsEntry("approvedBy", "reviewer")
                    .containsEntry("requiredChecks", "build").containsEntry("requiredChecksNotGreen", "build");
        });
    }

    @Test
    void anIncompletePolicy_isRefused() {
        List<RequiredCheck> none = List.of();
        List<RequiredCheck> twice = List.of(BUILD, BUILD);
        List<RequiredCheck> build = List.of(BUILD);
        Set<String> noRules = Set.of();

        assertThatThrownBy(() -> new ChangePolicy(0, "main", RULES, build))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ChangePolicy(1, "main", noRules, build))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ChangePolicy(1, "main", RULES, none))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ChangePolicy(1, "main", RULES, twice))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RequiredCheck(" ", MERGED_AT)).isInstanceOf(IllegalArgumentException.class);
    }

    private List<Finding> findingsFor(Change change) {
        return policy.examine(List.of(change), asDeclared).findings();
    }

    private static Change mergedAt(Instant mergedAt) {
        return new Change("abcdef0123", "author", mergedAt, Optional.of(new MergedPullRequest(7, "author", "head",
                mergedAt, List.of(new Review("reviewer", ReviewVerdict.APPROVED, "head", mergedAt)), List.of())));
    }
}
