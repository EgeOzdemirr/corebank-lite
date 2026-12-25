package io.github.egeozdemirr.corebank.itgc.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.contracts.ContractSchemaValidator;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.itgc.application.AccessReviewEvents;
import io.github.egeozdemirr.corebank.itgc.application.AccessReviewRecorder;
import io.github.egeozdemirr.corebank.itgc.application.AccessReviews;
import io.github.egeozdemirr.corebank.itgc.domain.review.AccessDecision;
import io.github.egeozdemirr.corebank.itgc.domain.review.AccessReview;
import io.github.egeozdemirr.corebank.itgc.domain.review.AccessReviewException;
import io.github.egeozdemirr.corebank.itgc.domain.review.RecommendedRemoval;
import io.github.egeozdemirr.corebank.itgc.domain.review.ReviewStatus;
import io.github.egeozdemirr.corebank.itgc.domain.review.ReviewVerdict;
import io.github.egeozdemirr.corebank.itgc.domain.review.StandingApproval;
import io.github.egeozdemirr.corebank.itgc.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.itgc.support.TestReviews;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Access reviews in PostgreSQL: kept for good, announced as stored, and never decided by the person they are about. */
@SpringBootTest
@Import(PostgresContainerConfiguration.class)
class AccessReviewsIT {

    private static final Duration A_DAY = Duration.ofDays(1);

    @Autowired
    private AccessReviewRecorder recorder;

    @Autowired
    private AccessReviews reviews;

    @Autowired
    private AccessReviewEvents events;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private JsonMapper jsonMapper;

    private AccessReview review;

    /** Each test's review is newer than those before it, or it would be a replaced one. */
    @BeforeEach
    void anOpenReview() {
        Instant latest = reviews.latest(1).stream().map(summary -> summary.openedAt().plus(A_DAY)).findFirst()
                .orElse(TestReviews.NOW);
        review = TestReviews.opened(latest);
        recorder.open(review);
    }

    @Test
    void aReviewIsReadAsItWasStored() {
        AccessDecision decision = TestReviews.decision(TestReviews.APPROVER, ReviewVerdict.KEEP, TestReviews.REVIEWER);
        assertThat(reviews.find(review.id()).orElseThrow()).usingRecursiveComparison().ignoringFields("accounts")
                .isEqualTo(review);
        assertThat(reviews.find(review.id()).orElseThrow().accounts())
                .containsExactlyInAnyOrderElementsOf(review.accounts());

        decide(review, decision);

        assertThat(reviews.find(review.id()).orElseThrow().decisions()).containsExactly(decision);
        assertThat(reviews.latest(1)).singleElement().satisfies(summary -> {
            assertThat(summary.id()).isEqualTo(review.id());
            assertThat(summary.status()).isEqualTo(ReviewStatus.OPEN);
            assertThat(List.of(summary.accountCount(), summary.decidedCount(), summary.removalCount()))
                    .containsExactly(6, 1, 0);
        });
        assertThat(reviews.find(UUID.randomUUID())).isEmpty();
    }

    /** Past the application, straight into the table: the account itself, and another one of the same employee. */
    @ParameterizedTest
    @CsvSource({TestReviews.REVIEWER + ", their own access",
        TestReviews.REVIEWERS_SECOND_ACCOUNT + ", their own access",
        TestReviews.ORPHAN + ", must be an employee", "id-of-nobody, must be an employee"})
    void theDatabaseRefusesADecisionOnOnesOwnAccess(String decidedBy, String refusal) {
        assertThatThrownBy(() -> insertDecision(TestReviews.REVIEWER, decidedBy))
                .isInstanceOf(DataAccessException.class).hasMessageContaining(refusal);

        insertDecision(TestReviews.REVIEWER, TestReviews.SECURITY_OFFICER);
        assertThat(reviews.find(review.id()).orElseThrow().decisions()).hasSize(1);
    }

    /** Neither do two reviewers vouch for each other, nor does information security decide on anybody else. */
    @ParameterizedTest
    @CsvSource({TestReviews.REVIEWER + ", " + TestReviews.OTHER_REVIEWER + ", needs an independent approval",
        TestReviews.REVIEWER + ", " + TestReviews.APPROVER + ", needs an independent approval",
        TestReviews.APPROVER + ", " + TestReviews.SECURITY_OFFICER + ", for a control reviewer"})
    void theDatabaseRefusesADecisionThatIsSomebodyElses(String accountId, String decidedBy, String refusal) {
        assertThatThrownBy(() -> insertDecision(accountId, decidedBy))
                .isInstanceOf(DataAccessException.class).hasMessageContaining(refusal);
    }

    /** The account is approved as whose it was in that review, by whoever the reviewer was there. */
    @Test
    void theLatestApprovalStands_untilAnotherDecision() {
        decide(review, new AccessDecision(TestReviews.REVIEWER, ReviewVerdict.KEEP, TestReviews.REASON,
                TestReviews.SECURITY_OFFICER, review.openedAt()));
        StandingApproval approval = new StandingApproval(TestReviews.REVIEWER, "E1", "E4");
        assertThat(reviews.standingApprovals()).contains(approval);

        AccessReview next = TestReviews.opened(review.openedAt().plusSeconds(1));
        recorder.open(next);
        assertThat(reviews.standingApprovals()).as("a new review alone changes nothing").contains(approval);
        decide(next, new AccessDecision(TestReviews.REVIEWER, ReviewVerdict.REMOVE, TestReviews.REASON,
                TestReviews.SECURITY_OFFICER, next.openedAt()));
        assertThat(reviews.standingApprovals()).extracting(StandingApproval::accountId)
                .doesNotContain(TestReviews.REVIEWER);
    }

    private void decide(AccessReview decidedIn, AccessDecision decision) {
        recorder.decide(decidedIn.id(), decision, TestReviews.rolesOf(decision.decidedBy()));
    }

    private void insertDecision(String accountId, String decidedBy) {
        jdbc.sql("""
                        INSERT INTO itgc_access_decision (review_id, account_id, verdict, reason, decided_by,
                                                          decided_at)
                        VALUES (:review, :account, 'KEEP', 'needed for the daily approvals', :decidedBy, :now)""")
                .param("review", review.id()).param("account", accountId).param("decidedBy", decidedBy)
                .param("now", Timestamp.from(TestReviews.NOW)).update();
    }

    @Test
    void twoReviewersAtOnce_makeOneDecision() {
        List<CompletableFuture<Void>> attempts = Stream.of(TestReviews.REVIEWER, TestReviews.OTHER_REVIEWER)
                .map(reviewer -> TestReviews.decision(TestReviews.APPROVER, ReviewVerdict.KEEP, reviewer))
                .map(decision -> CompletableFuture.runAsync(() -> decide(review, decision))).toList();

        assertThat(attempts.stream().filter(attempt -> refusedAsDecided(attempt)).count()).isOne();
        assertThat(reviews.find(review.id()).orElseThrow().decisions()).hasSize(1);
    }

    private static boolean refusedAsDecided(CompletableFuture<Void> attempt) {
        try {
            attempt.join();
            return false;
        } catch (CompletionException failure) {
            assertThat(failure.getCause()).isInstanceOfSatisfying(AccessReviewException.class,
                    refused -> assertThat(refused.errorCode()).isEqualTo("ALREADY_DECIDED"));
            return true;
        }
    }

    /** A new review replaces the unfinished one, whose decisions stand until the new one has its own. */
    @Test
    void theLatestDecisionOnAnAccountCounts_inWhicheverReview() {
        decide(review, decisionIn(review, ReviewVerdict.REMOVE));
        AccessReview next = TestReviews.opened(review.openedAt().plusSeconds(1));
        recorder.open(next);

        assertThat(reviews.find(review.id()).orElseThrow().status()).isEqualTo(ReviewStatus.SUPERSEDED);
        assertThat(reviews.latest(2)).extracting(summary -> summary.status())
                .containsExactly(ReviewStatus.OPEN, ReviewStatus.SUPERSEDED);
        assertThat(reviews.recommendedRemovals()).contains(new RecommendedRemoval(review.id(), TestReviews.APPROVER,
                Set.of("TRANSFER_APPROVE")));

        decide(next, decisionIn(next, ReviewVerdict.KEEP));
        assertThat(reviews.recommendedRemovals()).extracting(RecommendedRemoval::accountId)
                .doesNotContain(TestReviews.APPROVER);
    }

    private static AccessDecision decisionIn(AccessReview review, ReviewVerdict verdict) {
        return new AccessDecision(TestReviews.APPROVER, verdict, TestReviews.REASON, TestReviews.REVIEWER,
                review.openedAt());
    }

    /** The audit trail learns who decided what about which account; the reason and the logins stay here. */
    @Test
    void everyStepIsAnnounced_withoutTheReasonOrALogin() {
        decide(review, TestReviews.decision(TestReviews.APPROVER, ReviewVerdict.REMOVE,
                TestReviews.REVIEWER));

        List<String> stored = jdbc.sql("""
                        SELECT payload_ciphertext FROM outbox_event WHERE aggregate_id = :review
                        ORDER BY sequence_number""")
                .param("review", review.id()).query(byte[].class).list().stream()
                .map(event -> new String(event, StandardCharsets.UTF_8)).toList();
        assertThat(stored).hasSize(2).allSatisfy(event -> {
            assertThat(new ContractSchemaValidator().validate(EventCatalog.ACCESS_REVIEW_CHANGED_V1, event)).isEmpty();
            assertThat(event).doesNotContain(TestReviews.REASON.text(), "\"checker1", "TRANSFER_APPROVE");
        });
        JsonNode decided = jsonMapper.readTree(stored.getLast());
        assertThat(decided.path("actorUserId").asString()).isEqualTo(TestReviews.REVIEWER);
        assertThat(decided.path("payload").path("accountId").asString()).isEqualTo(TestReviews.APPROVER);
        assertThat(decided.path("payload").path("verdict").asString()).isEqualTo("REMOVE");
        assertThat(decided.path("payload").path("decidedCount").asInt()).isOne();
    }

    @Test
    void anEventOutsideTheReviewsTransaction_isRefused() {
        assertThatThrownBy(() -> events.opened(review)).isInstanceOf(IllegalTransactionStateException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"UPDATE itgc_access_review SET opened_by = 'x'", "DELETE FROM itgc_access_review",
        "TRUNCATE itgc_access_review CASCADE", "UPDATE itgc_access_review_account SET employee_id = NULL, title = NULL",
        "DELETE FROM itgc_access_review_account", "TRUNCATE itgc_access_review_account CASCADE",
        "UPDATE itgc_access_decision SET verdict = 'KEEP'", "DELETE FROM itgc_access_decision",
        "TRUNCATE itgc_access_decision"})
    void nothingChangesOrRemovesAReview(String statement) {
        insertDecision(TestReviews.REVIEWER, TestReviews.SECURITY_OFFICER);

        assertThatThrownBy(() -> jdbc.sql(statement).update()).isInstanceOf(DataAccessException.class)
                .hasMessageContaining("append-only");
    }
}
