package io.github.egeozdemirr.corebank.itgc.infrastructure.persistence;

import io.github.egeozdemirr.corebank.itgc.application.AccessReviewSummary;
import io.github.egeozdemirr.corebank.itgc.application.AccessReviews;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import io.github.egeozdemirr.corebank.itgc.domain.review.AccessDecision;
import io.github.egeozdemirr.corebank.itgc.domain.review.AccessReview;
import io.github.egeozdemirr.corebank.itgc.domain.review.RecommendedRemoval;
import io.github.egeozdemirr.corebank.itgc.domain.review.ReviewReason;
import io.github.egeozdemirr.corebank.itgc.domain.review.ReviewStatus;
import io.github.egeozdemirr.corebank.itgc.domain.review.ReviewVerdict;
import io.github.egeozdemirr.corebank.itgc.domain.review.StandingApproval;
import io.github.egeozdemirr.corebank.itgc.domain.review.ReviewedAccount;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The access reviews; the database refuses to change a row, and a decision on one's own access (V6) or on a reviewer's
 * by anybody but information security (V7).
 */
@Repository
class JdbcAccessReviews implements AccessReviews {

    private static final String REVIEW_ID = "reviewId";
    private static final String ACCOUNT_ID = "accountId";
    private static final String DECIDED_ACCOUNT = "account_id";
    private static final String SEPARATOR = " ";
    /** Whether a newer review exists; the id decides between two of the same instant. */
    private static final String REVIEW = """
            SELECT r.*, EXISTS (SELECT 1 FROM itgc_access_review newer
                                WHERE (newer.opened_at, newer.id) > (r.opened_at, r.id)) AS superseded
            FROM itgc_access_review r
            """;
    /** The latest decision on each account, in whichever review, with account and reviewer as they were then. */
    private static final String LATEST = """
            WITH latest AS (
                SELECT DISTINCT ON (d.account_id) d.account_id, d.review_id, d.verdict, a.realm_roles, a.employee_id,
                       reviewer.employee_id AS approved_by
                FROM itgc_access_decision d
                JOIN itgc_access_review_account a USING (review_id, account_id)
                JOIN itgc_access_review_account reviewer
                     ON reviewer.review_id = d.review_id AND reviewer.account_id = d.decided_by
                ORDER BY d.account_id, d.decided_at DESC, d.review_id)
            SELECT * FROM latest
            """;

    private final JdbcClient jdbc;

    JdbcAccessReviews(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void add(AccessReview review) {
        jdbc.sql("INSERT INTO itgc_access_review (id, opened_by, opened_at) VALUES (:reviewId, :openedBy, :openedAt)")
                .param(REVIEW_ID, review.id())
                .param("openedBy", review.openedBy())
                .param("openedAt", Timestamp.from(review.openedAt()))
                .update();
        review.accounts().forEach(account -> addAccount(review.id(), account));
    }

    private void addAccount(UUID reviewId, ReviewedAccount account) {
        jdbc.sql("""
                        INSERT INTO itgc_access_review_account (review_id, account_id, login, enabled, realm_roles,
                                                                employee_id, title)
                        VALUES (:reviewId, :accountId, :login, :enabled, :realmRoles, :employeeId, :title)""")
                .param(REVIEW_ID, reviewId)
                .param(ACCOUNT_ID, account.id())
                .param("login", account.subject().name())
                .param("enabled", account.enabled())
                .param("realmRoles", String.join(SEPARATOR, new TreeSet<>(account.realmRoles())))
                .param("employeeId", account.employeeId())
                .param("title", account.title())
                .update();
    }

    @Override
    public void addDecision(UUID reviewId, AccessDecision decision) {
        jdbc.sql("""
                        INSERT INTO itgc_access_decision (review_id, account_id, verdict, reason, decided_by,
                                                          decided_at)
                        VALUES (:reviewId, :accountId, :verdict, :reason, :decidedBy, :decidedAt)""")
                .param(REVIEW_ID, reviewId)
                .param(ACCOUNT_ID, decision.accountId())
                .param("verdict", decision.verdict().name())
                .param("reason", decision.reason().text())
                .param("decidedBy", decision.decidedBy())
                .param("decidedAt", Timestamp.from(decision.decidedAt()))
                .update();
    }

    @Override
    public Optional<AccessReview> find(UUID id) {
        return jdbc.sql(REVIEW + "WHERE r.id = :reviewId")
                .param(REVIEW_ID, id)
                .query((row, rowNumber) -> new AccessReview(id, row.getString("opened_by"),
                        instant(row, "opened_at"), accountsOf(id), decisionsOf(id), row.getBoolean("superseded")))
                .optional();
    }

    @Override
    public List<AccessReview> activeSince(Instant start) {
        return jdbc.sql("""
                        SELECT r.id FROM itgc_access_review r
                        WHERE r.opened_at >= :start
                           OR EXISTS (SELECT 1 FROM itgc_access_decision d
                                      WHERE d.review_id = r.id AND d.decided_at >= :start)
                        ORDER BY r.opened_at, r.id""")
                .param("start", Timestamp.from(start))
                .query(UUID.class).list().stream()
                .map(this::find).flatMap(Optional::stream).toList();
    }

    /** The lock comes first, in a statement of its own, so that what is read then holds every earlier decision. */
    @Override
    public Optional<AccessReview> findForDecision(UUID id) {
        jdbc.sql("SELECT id FROM itgc_access_review WHERE id = :reviewId FOR UPDATE")
                .param(REVIEW_ID, id).query(UUID.class).optional();
        return find(id);
    }

    private List<ReviewedAccount> accountsOf(UUID reviewId) {
        return jdbc.sql("""
                        SELECT * FROM itgc_access_review_account WHERE review_id = :reviewId
                        ORDER BY login, account_id""")
                .param(REVIEW_ID, reviewId)
                .query((row, rowNumber) -> new ReviewedAccount(
                        new Subject(row.getString(DECIDED_ACCOUNT), row.getString("login")), row.getBoolean("enabled"),
                        roles(row), row.getString("employee_id"), row.getString("title")))
                .list();
    }

    private List<AccessDecision> decisionsOf(UUID reviewId) {
        return jdbc.sql("""
                        SELECT * FROM itgc_access_decision WHERE review_id = :reviewId
                        ORDER BY decided_at, account_id""")
                .param(REVIEW_ID, reviewId)
                .query((row, rowNumber) -> new AccessDecision(row.getString(DECIDED_ACCOUNT),
                        ReviewVerdict.valueOf(row.getString("verdict")), new ReviewReason(row.getString("reason")),
                        row.getString("decided_by"), instant(row, "decided_at")))
                .list();
    }

    @Override
    public List<AccessReviewSummary> latest(int limit) {
        return jdbc.sql("""
                        SELECT r.*, lead(r.id) OVER (ORDER BY r.opened_at, r.id) IS NOT NULL AS superseded,
                               (SELECT count(*) FROM itgc_access_review_account a WHERE a.review_id = r.id) AS accounts,
                               (SELECT count(*) FROM itgc_access_decision d WHERE d.review_id = r.id) AS decided,
                               (SELECT count(*) FROM itgc_access_decision d
                                WHERE d.review_id = r.id AND d.verdict = 'REMOVE') AS removals
                        FROM itgc_access_review r
                        ORDER BY r.opened_at DESC, r.id DESC
                        LIMIT :limit""")
                .param("limit", limit)
                .query((row, rowNumber) -> new AccessReviewSummary(row.getObject("id", UUID.class),
                        row.getString("opened_by"), instant(row, "opened_at"),
                        ReviewStatus.of(row.getInt("decided") == row.getInt("accounts"), row.getBoolean("superseded")),
                        row.getInt("accounts"), row.getInt("decided"), row.getInt("removals")))
                .list();
    }

    @Override
    public List<RecommendedRemoval> recommendedRemovals() {
        return jdbc.sql(LATEST + "WHERE verdict = 'REMOVE' ORDER BY account_id")
                .query((row, rowNumber) -> new RecommendedRemoval(row.getObject("review_id", UUID.class),
                        row.getString(DECIDED_ACCOUNT), roles(row)))
                .list();
    }

    @Override
    public List<StandingApproval> standingApprovals() {
        return jdbc.sql(LATEST + "WHERE verdict = 'KEEP' ORDER BY account_id")
                .query((row, rowNumber) -> new StandingApproval(row.getString(DECIDED_ACCOUNT),
                        row.getString("employee_id"), row.getString("approved_by")))
                .list();
    }

    private static Set<String> roles(ResultSet row) throws SQLException {
        String roles = row.getString("realm_roles");
        return roles.isEmpty() ? Set.of() : Set.of(roles.split(SEPARATOR));
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        return row.getTimestamp(column).toInstant();
    }
}
