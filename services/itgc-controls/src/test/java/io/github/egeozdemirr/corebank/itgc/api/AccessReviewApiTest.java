package io.github.egeozdemirr.corebank.itgc.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

import io.github.egeozdemirr.corebank.itgc.application.AccessReviewRecorder;
import io.github.egeozdemirr.corebank.itgc.application.AccessReviewService;
import io.github.egeozdemirr.corebank.itgc.application.PeopleDirectory;
import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.domain.review.AccessReview;
import io.github.egeozdemirr.corebank.itgc.infrastructure.security.SecurityConfig;
import io.github.egeozdemirr.corebank.itgc.support.InMemoryAccessReviews;
import io.github.egeozdemirr.corebank.itgc.support.TestReviews;
import io.github.egeozdemirr.corebank.itgc.support.TestTokenConfiguration;
import io.github.egeozdemirr.corebank.itgc.support.TestTokens;
import io.github.egeozdemirr.corebank.security.ProblemDetailSecurityHandler;
import io.github.egeozdemirr.corebank.security.TokenProperties;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** The access review over HTTP with the production security rules and the real rules of the domain behind them. */
@WebMvcTest(AccessReviewController.class)
@Import(AccessReviewApiTest.Configuration.class)
class AccessReviewApiTest {

    private static final String REVIEWS = "/api/v1/itgc/access-reviews";
    private static final String KEEP = "{\"verdict\": \"KEEP\", \"reason\": \"needed for the daily approvals\"}";
    private static final String ROLE = "ITGC_REVIEWER";
    private static final String SECURITY = "INFOSEC_OFFICER";

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private InMemoryAccessReviews reviews;

    @MockitoBean
    private PeopleDirectory directory;

    private final AccessReview review = TestReviews.opened(TestReviews.NOW);

    @BeforeEach
    void anOpenReview() {
        given(directory.people()).willReturn(TestReviews.people());
        reviews.add(review);
    }

    /** The one who decides is the one the token names: the body cannot say otherwise. */
    @Test
    void nobodyDecidesOnTheirOwnAccess() {
        assertThat(decide(TestReviews.REVIEWER, TestReviews.REVIEWER, KEEP)).hasStatus(HttpStatus.FORBIDDEN)
                .bodyJson().extractingPath("$.errorCode").isEqualTo("OWN_ACCESS");
        assertThat(decide(TestReviews.REVIEWERS_SECOND_ACCOUNT, TestReviews.REVIEWER, KEEP))
                .hasStatus(HttpStatus.FORBIDDEN).bodyJson().extractingPath("$.errorCode").isEqualTo("OWN_ACCESS");
        assertThat(decide(TestReviews.REVIEWER, TestReviews.REVIEWER, """
                {"verdict": "KEEP", "reason": "needed for the daily approvals", "decidedBy": "%s"}"""
                .formatted(TestReviews.OTHER_REVIEWER))).hasStatus4xxClientError();
        assertThat(reviews.find(review.id()).orElseThrow().decisions()).isEmpty();
    }

    /** The reviewers decide on everybody but each other, and information security on them only. */
    @Test
    void aReviewersAccessNeedsAnIndependentApproval() {
        assertThat(decide(TestReviews.REVIEWER, TestReviews.OTHER_REVIEWER, KEEP)).hasStatus(HttpStatus.FORBIDDEN)
                .bodyJson().extractingPath("$.errorCode").isEqualTo("INDEPENDENT_APPROVAL_REQUIRED");
        assertThat(decideAsSecurity(TestReviews.APPROVER)).hasStatus(HttpStatus.FORBIDDEN)
                .bodyJson().extractingPath("$.errorCode").isEqualTo("CONTROL_REVIEWER_REQUIRED");
        assertThat(reviews.find(review.id()).orElseThrow().decisions()).isEmpty();
    }

    @Test
    void anIndependentDecision_isShownInTheReview() {
        assertThat(decideAsSecurity(TestReviews.REVIEWER)).hasStatus(HttpStatus.CREATED)
                .bodyJson().isLenientlyEqualTo("""
                        {"verdict": "KEEP", "decidedBy": "id-security1", "decidedAt": "2026-12-25T06:00:00Z"}""");
        assertThat(decideAsSecurity(TestReviews.REVIEWER)).hasStatus(HttpStatus.CONFLICT)
                .bodyJson().extractingPath("$.errorCode").isEqualTo("ALREADY_DECIDED");

        for (String reader : List.of("AUDIT_READ", SECURITY)) {
            assertThat(get(REVIEWS + "/" + review.id(), reader)).hasStatusOk().bodyJson().isLenientlyEqualTo("""
                    {"status": "OPEN", "openedBy": "id-reviewer1", "accounts": [
                      {"accountId": "id-reviewer1", "login": "reviewer1", "employeeId": "E1", "enabled": true,
                       "realmRoles": ["ITGC_REVIEWER"],
                       "decision": {"verdict": "KEEP", "reason": "needed for the daily approvals"}},
                      {"login": "reviewer1-old", "decision": null}, {"login": "reviewer2"}, {"login": "checker1"},
                      {"login": "orphan", "employeeId": null, "title": null}, {"login": "security1"}]}""");
        }
    }

    /** Its part ends with the reviewers' accounts: it opens no review and reads no control's result. */
    @Test
    void informationSecurityOpensNoReview() {
        assertThat(post(REVIEWS, null, TestTokens.staff(TestReviews.SECURITY_OFFICER, SECURITY)))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(get("/api/v1/itgc/control-runs", SECURITY)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(get("/api/v1/itgc/findings", SECURITY)).hasStatus(HttpStatus.FORBIDDEN);
    }

    @Test
    void aReviewCoversTheAccountsAsTheyAreNow() {
        assertThat(post(REVIEWS, null, TestTokens.staff(TestReviews.REVIEWER, ROLE))).hasStatus(HttpStatus.CREATED)
                .bodyJson().extractingPath("$.accounts[*].login").asArray().hasSize(6).doesNotContain("customer1");
        assertThat(get(REVIEWS + "?limit=1", ROLE)).hasStatusOk().bodyJson().extractingPath("$.reviews").asArray()
                .hasSize(1);
    }

    /** An empty review would be complete at once, and clean. */
    @Test
    void withoutTheUserDirectory_noReviewIsOpened() {
        given(directory.people()).willThrow(new SourceUnavailableException(UnavailableReason.NO_ANSWER));

        assertThat(post(REVIEWS, null, TestTokens.staff(TestReviews.REVIEWER, ROLE)))
                .hasStatus(HttpStatus.SERVICE_UNAVAILABLE)
                .bodyJson().extractingPath("$.errorCode").isEqualTo("SOURCE_UNAVAILABLE");
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"verdict\": \"KEEP\"}", "{\"verdict\": \"KEEP\", \"reason\": \"short\"}",
        "{\"verdict\": \"MAYBE\", \"reason\": \"needed for the daily approvals\"}"})
    void aMalformedDecision_isInvalid(String body) {
        assertThat(decide(TestReviews.APPROVER, TestReviews.REVIEWER, body)).hasStatus(HttpStatus.BAD_REQUEST)
                .bodyJson().extractingPath("$.errorCode").isEqualTo("INVALID_REQUEST");
    }

    @Test
    void aReasonWithAPersonalNumber_isRefused() {
        assertThat(decide(TestReviews.APPROVER, TestReviews.REVIEWER,
                "{\"verdict\": \"KEEP\", \"reason\": \"belongs to 12345678901\"}"))
                .hasStatus(HttpStatus.UNPROCESSABLE_CONTENT)
                .bodyJson().extractingPath("$.errorCode").isEqualTo("INVALID_REASON");
    }

    @Test
    void anUnknownReview_isNotFound() {
        assertThat(get(REVIEWS + "/" + UUID.randomUUID(), ROLE)).hasStatus(HttpStatus.NOT_FOUND)
                .bodyJson().extractingPath("$.errorCode").isEqualTo("ACCESS_REVIEW_NOT_FOUND");
    }

    /** Auditors read, and whoever administers the accounts does not decide which of them stay. */
    @ParameterizedTest
    @ValueSource(strings = {"AUDIT_READ", "USER_ADMIN", "AML_SUPERVISOR", "ITGC_COLLECTOR"})
    void onlyTheReviewerOpensAndDecides(String role) {
        String token = TestTokens.staff(TestReviews.OTHER_REVIEWER, role);

        assertThat(post(REVIEWS, null, token)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(post(decisionOn(TestReviews.APPROVER), KEEP, token)).hasStatus(HttpStatus.FORBIDDEN);
    }

    /** A decision is a person's: a service account given the role still decides and reads nothing. */
    @Test
    void aTokenWithoutALogin_isForbidden() {
        String machine = TestTokens.forSubject(TestReviews.OTHER_REVIEWER).roles(ROLE).withoutSession().sign();

        assertThat(post(decisionOn(TestReviews.APPROVER), KEEP, machine)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.get().uri(REVIEWS).header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(machine)))
                .hasStatus(HttpStatus.FORBIDDEN);
    }

    private MvcTestResult decide(String accountId, String reviewer, String body) {
        return post(decisionOn(accountId), body, TestTokens.staff(reviewer, ROLE));
    }

    private MvcTestResult decideAsSecurity(String accountId) {
        return post(decisionOn(accountId), KEEP, TestTokens.staff(TestReviews.SECURITY_OFFICER, SECURITY));
    }

    private String decisionOn(String accountId) {
        return REVIEWS + "/" + review.id() + "/accounts/" + accountId + "/decision";
    }

    private MvcTestResult post(String path, String body, String token) {
        MockMvcTester.MockMvcRequestBuilder request = mvc.post().uri(path)
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(token));
        return body == null ? request.exchange()
                : request.contentType(MediaType.APPLICATION_JSON).content(body).exchange();
    }

    private MvcTestResult get(String path, String role) {
        return mvc.get().uri(path).header(HttpHeaders.AUTHORIZATION,
                TestTokens.bearer(TestTokens.staff("reader-1", role))).exchange();
    }

    @TestConfiguration(proxyBeanMethods = false)
    @EnableConfigurationProperties(TokenProperties.class)
    @Import({SecurityConfig.class, ProblemDetailSecurityHandler.class, TestTokenConfiguration.class})
    static class Configuration {

        @Bean
        InMemoryAccessReviews reviews() {
            return new InMemoryAccessReviews();
        }

        @Bean
        AccessReviewService accessReviewService(PeopleDirectory directory, InMemoryAccessReviews reviews) {
            return new AccessReviewService(directory, TestReviews.SCOPE, reviews,
                    new AccessReviewRecorder(reviews, reviews), Clock.fixed(TestReviews.NOW, ZoneOffset.UTC));
        }
    }
}
