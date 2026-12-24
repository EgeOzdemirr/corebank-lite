package io.github.egeozdemirr.corebank.itgc.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.itgc.application.SodMatrixInForce;
import io.github.egeozdemirr.corebank.itgc.domain.sod.RoleConflict;
import io.github.egeozdemirr.corebank.itgc.domain.sod.RoleName;
import io.github.egeozdemirr.corebank.itgc.domain.sod.SodMatrix;
import io.github.egeozdemirr.corebank.itgc.infrastructure.security.SecurityConfig;
import io.github.egeozdemirr.corebank.itgc.support.TestTokenConfiguration;
import io.github.egeozdemirr.corebank.itgc.support.TestTokens;
import io.github.egeozdemirr.corebank.security.ProblemDetailSecurityHandler;
import io.github.egeozdemirr.corebank.security.TokenProperties;
import java.time.Instant;
import java.util.List;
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

/** The matrix over HTTP with the production security rules: the reviewer and auditors read it, nobody changes it. */
@WebMvcTest(SodMatrixController.class)
@Import(SodMatrixApiTest.Configuration.class)
class SodMatrixApiTest {

    private static final String MATRIX = "/api/v1/itgc/sod-matrix";
    private static final String REVIEWER = "ITGC_REVIEWER";

    @Autowired
    private MockMvcTester mvc;

    @ParameterizedTest
    @ValueSource(strings = {REVIEWER, "AUDIT_READ"})
    void theReviewerAndAuditors_readTheMatrix(String role) {
        assertThat(get(MATRIX, TestTokens.staff("reader-1", role))).hasStatusOk().bodyJson().isStrictlyEqualTo("""
                {"version": 3, "registeredAt": "2026-12-24T09:00:00Z",
                 "conflicts": [{"roles": ["ITGC_REVIEWER", "USER_ADMIN"], "reason": "a reason"}],
                 "serviceRoles": ["LEDGER_POSTING"]}""");
    }

    /** The staff the controls look at, and customers. */
    @ParameterizedTest
    @ValueSource(strings = {"USER_ADMIN", "AML_ANALYST", "AML_SUPERVISOR", "TRANSFER_CREATE", "TRANSFER_APPROVE",
        "TRANSFER_REVERSE", "ACCOUNT_ADMIN"})
    void otherRoles_areForbidden(String role) {
        assertThat(get(MATRIX, TestTokens.staff("staff-1", role)))
                .hasStatus(HttpStatus.FORBIDDEN).hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    void anythingNotListed_isForbiddenEvenForTheReviewer() {
        String reviewer = TestTokens.staff("reviewer-1", REVIEWER);

        assertThat(mvc.put().uri(MATRIX).header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(reviewer)))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(get("/api/v1/itgc", reviewer)).hasStatus(HttpStatus.FORBIDDEN);
    }

    @Test
    void noToken_aTokenForAnotherService_andASystemSubject_areUnauthorised() {
        assertThat(mvc.get().uri(MATRIX)).hasStatus(HttpStatus.UNAUTHORIZED)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(get(MATRIX, TestTokens.forSubject("reviewer-1").roles(REVIEWER).audience("aml-monitor").sign()))
                .hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(get(MATRIX, TestTokens.staff("system:itgc-sod-01", REVIEWER)))
                .hasStatus(HttpStatus.UNAUTHORIZED);
    }

    private MvcTestResult get(String path, String token) {
        return mvc.get().uri(path).header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(token)).exchange();
    }

    @TestConfiguration(proxyBeanMethods = false)
    @EnableConfigurationProperties(TokenProperties.class)
    @Import({SecurityConfig.class, ProblemDetailSecurityHandler.class, TestTokenConfiguration.class})
    static class Configuration {

        @Bean
        SodMatrixInForce sodMatrixInForce() {
            RoleConflict conflict = new RoleConflict(
                    List.of(new RoleName(REVIEWER), new RoleName("USER_ADMIN")), "a reason");
            return new SodMatrixInForce(new SodMatrix(3, List.of(conflict),
                    List.of(new RoleName("LEDGER_POSTING"))), Instant.parse("2026-12-24T09:00:00Z"));
        }
    }
}
