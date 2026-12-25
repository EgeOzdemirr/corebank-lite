package io.github.egeozdemirr.corebank.itgc.infrastructure.github;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.itgc.domain.change.Change;
import io.github.egeozdemirr.corebank.itgc.domain.change.ChangePolicy;
import io.github.egeozdemirr.corebank.itgc.domain.control.AuditPeriod;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableTest;
import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * ITGC-CM-01 finds every change that breaks the policy on purpose and no other, judging with the policy in force what
 * the real adapter reads. The breaches are made up here: nobody pushes an unapproved change to main to test a control.
 */
class SeededViolationsTest {

    private final JsonNode violations = read();
    private final ChangePolicy policy = TestGitHub.policy().toPolicy();
    private FakeGitHub github;

    @BeforeEach
    void start() throws IOException {
        github = new FakeGitHub(violations.path("answers"));
    }

    @AfterEach
    void stop() {
        github.close();
    }

    @Test
    void everySeededViolationIsFound_andNothingElse() {
        Examination examination = examine(FakeGitHub.TOKEN);

        List<String> expected = violations.path("expectedFindings").valueStream().map(finding -> String.join(" | ",
                finding.path("code").asString(), finding.path("subject").asString(),
                finding.path("matter").asString())).toList();
        assertThat(examination.findings()).extracting(finding -> String.join(" | ", finding.code(),
                finding.subject().name(), finding.matter())).containsExactlyInAnyOrderElementsOf(expected);
        assertThat(examination.population().size()).isEqualTo(violations.path("answers").path("/commits").size());
    }

    /** #10 was merged before the audit period. a2000000 only says so: GitHub shows what was merged on top of it. */
    @Test
    void onlyWhatGitHubDatesBeforeThePeriod_isReportedApart() {
        AuditPeriod period = new AuditPeriod(1, LocalDate.parse("2026-12-09"), ZoneId.of("Europe/Istanbul"), "why");
        Examination examination = examine(FakeGitHub.TOKEN);

        assertThat(examination.before(period).findings()).hasSize(2)
                .extracting(finding -> finding.subject().name()).containsOnly("#10");
        assertThat(examination.before(period).populationSize()).isOne();
        assertThat(examination.within(period).findings()).extracting(finding -> finding.subject().name())
                .contains("a2000000").doesNotContain("#10");
    }

    @Test
    void theReportShowsTheBranchsRules_andSaysThatNobodySeesWhoMayBypassThem() {
        Examination examination = examine(FakeGitHub.TOKEN);

        assertThat(examination.evidence()).anySatisfy(line -> {
            assertThat(line.item().subject().id()).isEqualTo("branch:main:pull_request");
            assertThat(line.item().facts()).containsEntry("required_approving_review_count", "0")
                    .containsEntry("allowed_merge_methods", "[\"squash\"]");
        });
        assertThat(examination.unavailableTests()).containsExactly(
                new UnavailableTest(ChangePolicy.BYPASS_ALLOWED, UnavailableReason.NEEDS_WRITE_ACCESS));
    }

    /** The repository is public: GitHub answers 200 to a token it does not know as well, with the anonymous limit. */
    @Test
    void theSameAnswersWithoutACountedToken_areNoSource() {
        assertThatThrownBy(() -> examine("some-other-token")).isInstanceOfSatisfying(
                SourceUnavailableException.class,
                unavailable -> assertThat(unavailable.reason()).isEqualTo(UnavailableReason.TOKEN_NOT_COUNTED));
    }

    private Examination examine(String token) {
        GitHubProperties properties = TestGitHub.properties(github.uri(), token);
        GitHubChangeHistory history = GitHubConfig.changeHistory(RestClient.builder(), properties,
                TestGitHub.policy(), new GitHubToken(properties, Clock.systemUTC()));
        List<Change> changes = history.changes();
        return policy.examine(changes, history.protection());
    }

    private static JsonNode read() {
        try (InputStream file = new ClassPathResource("github/violations.json").getInputStream()) {
            return JsonMapper.shared().readTree(file);
        } catch (IOException unreadable) {
            throw new IllegalStateException("the seeded violations cannot be read", unreadable);
        }
    }
}
