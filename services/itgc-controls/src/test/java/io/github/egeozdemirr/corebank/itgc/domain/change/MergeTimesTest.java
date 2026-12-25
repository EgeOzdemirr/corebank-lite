package io.github.egeozdemirr.corebank.itgc.domain.change;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Whoever pushes past the pull requests writes the commit's date, too: it must not choose the audit period. */
class MergeTimesTest {

    private static final Instant EARLIER = Instant.parse("2026-12-01T12:00:00Z");
    private static final Instant LATER = Instant.parse("2026-12-20T12:00:00Z");

    private final Change later = merged(2, LATER);
    private final Change earlier = merged(1, EARLIER);

    @Test
    void aPullRequestsTimeIsItsMerge_whateverTheCommitSays() {
        assertThat(new MergeTimes(List.of(later, earlier)).bySubject()).hasSize(2)
                .containsEntry(later.subject(), LATER).containsEntry(earlier.subject(), EARLIER);
    }

    @Test
    void aPushDatedBack_isNoEarlierThanWhatWasMergedOnTopOfIt() {
        Change push = pushed("push");

        assertThat(new MergeTimes(List.of(later, push, earlier)).bySubject()).containsEntry(push.subject(), LATER);
        assertThat(new MergeTimes(List.of(later, earlier, push)).bySubject())
                .containsEntry(push.subject(), EARLIER);
    }

    /** Nothing is merged on top of it yet, so nothing says that it is old. */
    @Test
    void theNewestPushHasNoTime() {
        Change first = pushed("first");
        Change second = pushed("second");

        assertThat(new MergeTimes(List.of(second, first, later)).bySubject())
                .doesNotContainKeys(first.subject(), second.subject());
    }

    private static Change pushed(String sha) {
        return new Change(sha, "author", Instant.EPOCH, Optional.empty());
    }

    private static Change merged(int number, Instant mergedAt) {
        return new Change("sha" + number, "author", Instant.EPOCH, Optional.of(
                new MergedPullRequest(number, "author", "head", mergedAt, List.of(), List.of())));
    }
}
