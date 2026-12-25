package io.github.egeozdemirr.corebank.itgc.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.itgc.domain.acceptance.RiskAcceptances;
import io.github.egeozdemirr.corebank.itgc.domain.change.BranchProtection;
import io.github.egeozdemirr.corebank.itgc.domain.change.BranchRule;
import io.github.egeozdemirr.corebank.itgc.domain.change.Change;
import io.github.egeozdemirr.corebank.itgc.domain.change.ChangeCompensations;
import io.github.egeozdemirr.corebank.itgc.domain.change.ChangePolicy;
import io.github.egeozdemirr.corebank.itgc.domain.change.RequiredCheck;
import io.github.egeozdemirr.corebank.itgc.domain.control.EvidenceLine;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import io.github.egeozdemirr.corebank.itgc.domain.control.TokenHealth;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The control watches the token it looks with, besides what it looks at. */
class ChangeManagementControlTest {

    private static final Instant NOW = Instant.parse("2027-03-11T12:00:00Z");
    private static final Subject GITHUB = new Subject("github", "GitHub");
    private static final TokenWarning TWO_WEEKS = new TokenWarning(Duration.ofDays(14));

    @ParameterizedTest
    @CsvSource({"2027-03-25T12:00:01Z, ''", "2027-03-25T12:00:00Z, EXPIRES_SOON",
        "2027-03-11T12:00:01Z, EXPIRES_SOON"})
    void fromFourteenDaysBeforeItExpires_theReportAsksForANewToken(Instant expiresAt, String warning) {
        assertThat(tokenLineOf(Optional.of(expiresAt))).containsEntry("expiresAt", expiresAt.toString())
                .containsEntry("warning", warning);
    }

    @Test
    void aTokenThatNeverExpires_isReported() {
        assertThat(tokenLineOf(Optional.empty())).containsEntry("expiresAt", "")
                .containsEntry("warning", "NO_EXPIRY_DATE");
    }

    @Test
    void aWarningOnTheDayItself_wouldBeNone() {
        assertThatThrownBy(() -> new TokenWarning(Duration.ZERO)).isInstanceOf(IllegalArgumentException.class);
    }

    private static Map<String, String> tokenLineOf(Optional<Instant> expiresAt) {
        ItgcControl control = new ChangeManagementControl(
                new ChangeCompensations(new ChangePolicy(3, "main", Set.of("deletion"),
                        List.of(new RequiredCheck("build", NOW))), "gate"),
                new RiskAcceptances(2, List.of()), new OneChange(), () -> new TokenHealth(GITHUB, expiresAt), TWO_WEEKS,
                Clock.fixed(NOW, ZoneOffset.UTC));
        assertThat(control.definition().basis()).isEqualTo("change-policy v3 risk-acceptances v2");
        List<EvidenceLine> evidence = control.examine().evidence();
        assertThat(evidence).extracting(EvidenceLine::kind).containsExactly("BRANCH_RULE", "SOURCE_TOKEN");
        return evidence.getLast().item().facts();
    }

    private static final class OneChange implements ChangeHistory {

        @Override
        public List<Change> changes() {
            return List.of(new Change("abcdef0123", "author", NOW, Optional.empty()));
        }

        @Override
        public BranchProtection protection() {
            return new BranchProtection(List.of(new BranchRule("deletion", Map.of())), Set.of("build"));
        }
    }
}
