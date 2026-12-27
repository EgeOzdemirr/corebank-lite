package io.github.egeozdemirr.corebank.aml.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.application.ReadRiskScoreService;
import io.github.egeozdemirr.corebank.aml.application.RecordViewService;
import io.github.egeozdemirr.corebank.aml.application.RiskScoreReader;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerAlert;
import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerId;
import io.github.egeozdemirr.corebank.aml.domain.risk.RiskScore;
import io.github.egeozdemirr.corebank.aml.domain.risk.RiskScoreModel;
import io.github.egeozdemirr.corebank.aml.domain.risk.ScoredAlert;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleId;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleReference;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleVersion;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleWeight;
import io.github.egeozdemirr.corebank.aml.infrastructure.security.SecurityConfig;
import io.github.egeozdemirr.corebank.aml.support.RecordedViews;
import io.github.egeozdemirr.corebank.aml.support.TestTokenConfiguration;
import io.github.egeozdemirr.corebank.aml.support.TestTokens;
import io.github.egeozdemirr.corebank.security.ProblemDetailSecurityHandler;
import io.github.egeozdemirr.corebank.security.TokenProperties;
import java.io.UnsupportedEncodingException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * A customer's risk score over HTTP (ADR-0028, K20) with the production security rules: AML analysts and supervisors
 * read it, nobody else does, and the answer carries ids, rule versions and numbers only.
 */
@WebMvcTest(RiskScoreController.class)
@Import(RiskScoreApiTest.Configuration.class)
class RiskScoreApiTest {

    private static final String AML_ANALYST = "AML_ANALYST";
    private static final String AML_SUPERVISOR = "AML_SUPERVISOR";
    private static final Instant NOW = Instant.parse("2026-12-21T12:00:00Z");
    private static final Duration HALF_LIFE = Duration.ofDays(90);
    private static final UUID CUSTOMER = UUID.fromString("c1000000-0000-4000-8000-000000000001");

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private InMemoryRiskScores scores;

    @Autowired
    private RecordedViews views;

    @BeforeEach
    void customerHasAScoreOfTwoAlerts() {
        scores.clear();
        scores.keep(RiskScore.of(new CustomerId(CUSTOMER), new RiskScoreModel(1, HALF_LIFE), NOW, List.of(
                alert("R02", "2.00", NOW.minus(HALF_LIFE)),
                alert("R01", "1.50", NOW))));
    }

    @ParameterizedTest
    @ValueSource(strings = {AML_ANALYST, AML_SUPERVISOR})
    void amlStaff_readTheScoreWithItsBreakdown_largestFirst(String role) throws UnsupportedEncodingException {
        MvcTestResult read = get(riskScoreOf(CUSTOMER), TestTokens.staff("aml-staff-1", role));

        assertThat(read).hasStatusOk();
        assertThat(read).bodyJson().extractingPath("$.customerId").isEqualTo(CUSTOMER.toString());
        assertThat(read).bodyJson().extractingPath("$.score").isEqualTo("2.50");
        assertThat(read).bodyJson().extractingPath("$.modelVersion").isEqualTo(1);
        assertThat(read).bodyJson().extractingPath("$.contributions[*].ruleId").asArray()
                .containsExactly("R01", "R02");
        assertThat(read).bodyJson().extractingPath("$.contributions[1].weight").isEqualTo("2.00");
        assertThat(read).bodyJson().extractingPath("$.contributions[1].decay").isEqualTo("0.500000");
        assertThat(read).bodyJson().extractingPath("$.contributions[1].contribution").isEqualTo("1.0000");
        assertThat(read.getResponse().getContentAsString()).doesNotContain("name", "iban", "accountId");
    }

    @Test
    void aCustomerWithoutAScore_isNotFound() {
        MvcTestResult read = get(riskScoreOf(UUID.randomUUID()), TestTokens.staff("aml-analyst-1", AML_ANALYST));

        assertThat(read).hasStatus(HttpStatus.NOT_FOUND).hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(read).bodyJson().extractingPath("$.errorCode").isEqualTo("RISK_SCORE_NOT_FOUND");
    }

    @Test
    void aMalformedCustomerId_isABadRequest() {
        MvcTestResult read = get("/api/v1/aml/customers/not-a-uuid/risk-score",
                TestTokens.staff("aml-analyst-1", AML_ANALYST));

        assertThat(read).hasStatus(HttpStatus.BAD_REQUEST).bodyJson().extractingPath("$.errorCode")
                .isEqualTo(GlobalExceptionHandler.INVALID_REQUEST);
    }

    /** Segregation of duties: staff of P1, auditors and customers see no monitoring data. */
    @ParameterizedTest
    @ValueSource(strings = {"AUDIT_READ", "TRANSFER_APPROVE", "TRANSFER_CREATE", "ACCOUNT_ADMIN", "USER_ADMIN"})
    void otherRoles_areForbidden(String role) {
        assertThat(get(riskScoreOf(CUSTOMER), TestTokens.staff("staff-1", role)))
                .hasStatus(HttpStatus.FORBIDDEN).hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    void anythingNotListed_isForbiddenEvenForAmlStaff() {
        String supervisor = TestTokens.staff("aml-supervisor-1", AML_SUPERVISOR);

        assertThat(mvc.post().uri(riskScoreOf(CUSTOMER))
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(supervisor))).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(get("/api/v1/aml/customers", supervisor)).hasStatus(HttpStatus.FORBIDDEN);
    }

    @Test
    void noToken_aTokenForAnotherService_andASystemSubject_areUnauthorised() {
        assertThat(mvc.get().uri(riskScoreOf(CUSTOMER))).hasStatus(HttpStatus.UNAUTHORIZED)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(get(riskScoreOf(CUSTOMER),
                TestTokens.forSubject("aml-analyst-1").roles(AML_ANALYST).audience("audit-service").sign()))
                .hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(get(riskScoreOf(CUSTOMER), TestTokens.staff("system:aml-risk-score", AML_ANALYST)))
                .hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void lookingAtAScore_takesAReason_andNamesTheCustomer() {
        String analyst = TestTokens.staff("aml-analyst-1", AML_ANALYST);
        views.clear();

        assertThat(mvc.get().uri(riskScoreOf(CUSTOMER)).header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(analyst))
                .exchange()).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(views.all()).isEmpty();
        assertThat(get(riskScoreOf(CUSTOMER), analyst)).hasStatusOk();
        assertThat(views.all()).singleElement().extracting(view -> view.items().customers())
                .isEqualTo(List.of(new CustomerId(CUSTOMER)));
    }

    private MvcTestResult get(String path, String token) {
        return view(path, "INVESTIGATION", token);
    }

    private MvcTestResult view(String path, String reason, String token) {
        return mvc.get().uri(path).param(ViewerResolver.REASON, reason)
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(token)).exchange();
    }

    private static String riskScoreOf(UUID customer) {
        return "/api/v1/aml/customers/" + customer + "/risk-score";
    }

    private static CustomerAlert alert(String rule, String weight, Instant detectedAt) {
        return new CustomerAlert(new ScoredAlert(new AlertId(UUID.randomUUID()),
                new RuleReference(new RuleId(rule), new RuleVersion(1)), new RuleWeight(new BigDecimal(weight)),
                detectedAt), Optional.empty());
    }

    /** The production security and use case over a score kept in memory. */
    @TestConfiguration(proxyBeanMethods = false)
    @EnableConfigurationProperties(TokenProperties.class)
    @Import({SecurityConfig.class, ProblemDetailSecurityHandler.class,
            TestTokenConfiguration.class, ReadRiskScoreService.class, RecordViewService.class,
            ViewerResolver.class, WebConfig.class})
    static class Configuration {

        @Bean
        RecordedViews recordedViews() {
            return new RecordedViews();
        }

        @Bean
        Clock clock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }

        @Bean
        InMemoryRiskScores inMemoryRiskScores() {
            return new InMemoryRiskScores();
        }
    }

    static final class InMemoryRiskScores implements RiskScoreReader {

        private final Map<CustomerId, RiskScore> scores = new HashMap<>();

        void keep(RiskScore score) {
            scores.put(score.customer(), score);
        }

        void clear() {
            scores.clear();
        }

        @Override
        public Optional<RiskScore> find(CustomerId customer) {
            return Optional.ofNullable(scores.get(customer));
        }
    }
}
