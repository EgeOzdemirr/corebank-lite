package io.github.egeozdemirr.corebank.audit.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;

import io.github.egeozdemirr.corebank.audit.application.VerifyAuditChainService;
import io.github.egeozdemirr.corebank.audit.domain.verification.BreakReason;
import io.github.egeozdemirr.corebank.audit.domain.verification.ChainBreak;
import io.github.egeozdemirr.corebank.audit.domain.verification.ChainVerification;
import io.github.egeozdemirr.corebank.audit.support.TestTokens;
import io.github.egeozdemirr.corebank.audit.support.WebSecurityTestConfiguration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.context.request.ServletWebRequest;

@WebMvcTest(AuditController.class)
@Import(WebSecurityTestConfiguration.class)
class AuditControllerTest {

    private static final String VERIFY = "/audit/verify";

    @Autowired
    private MockMvcTester mvc;

    @MockitoBean
    private VerifyAuditChainService verifyAuditChainService;

    @Test
    void validChain_isReportedWithTheVerifiedCount() {
        given(verifyAuditChainService.verify()).willReturn(ChainVerification.valid(42));

        MvcTestResult result = verifyAs(TestTokens.auditor());

        assertThat(result).hasStatusOk().bodyJson().isLenientlyEqualTo("""
                {"status":"VALID","verifiedRecords":42,"firstBrokenSequenceNumber":null,"breakReason":null}""");
    }

    /** A broken chain is a finding, not a failed request. */
    @Test
    void brokenChain_isReportedWithStatusOkAndTheFirstBreak() {
        given(verifyAuditChainService.verify()).willReturn(
                ChainVerification.broken(6, new ChainBreak(7, BreakReason.RECORD_HASH_MISMATCH)));

        MvcTestResult result = verifyAs(TestTokens.auditor());

        assertThat(result).hasStatusOk().bodyJson().isLenientlyEqualTo("""
                {"status":"BROKEN","verifiedRecords":6,"firstBrokenSequenceNumber":7,
                 "breakReason":"RECORD_HASH_MISMATCH"}""");
    }

    @Test
    void unexpectedError_isAProblemWithoutDetails() {
        given(verifyAuditChainService.verify()).willThrow(new IllegalStateException("connection refused"));

        MvcTestResult result = verifyAs(TestTokens.auditor());

        assertThat(result).hasStatus(HttpStatus.INTERNAL_SERVER_ERROR).bodyJson()
                .extractingPath("$.errorCode").isEqualTo(GlobalExceptionHandler.INTERNAL_ERROR);
        assertThat(result).bodyText().doesNotContain("connection refused");
    }

    /** Security answers first: what the rules do not list is denied, so a wrong method never reaches MVC. */
    @Test
    void unlistedMethod_isDeniedEvenWithTheRole() {
        MvcTestResult result = mvc.post().uri(VERIFY)
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(TestTokens.auditor())).exchange();

        assertThat(result).hasStatus(HttpStatus.FORBIDDEN);
        verifyNoInteractions(verifyAuditChainService);
    }

    /** The security rules now answer wrong methods first; the handler still tags such errors if one gets through. */
    @Test
    void frameworkDetectedRequestError_isAnInvalidRequest() throws Exception {
        ResponseEntity<Object> response = new GlobalExceptionHandler().handleException(
                new HttpRequestMethodNotSupportedException("POST"),
                new ServletWebRequest(new MockHttpServletRequest("POST", VERIFY)));

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(((ProblemDetail) response.getBody()).getProperties())
                .containsEntry(GlobalExceptionHandler.ERROR_CODE_PROPERTY, GlobalExceptionHandler.INVALID_REQUEST);
    }

    @Test
    void withoutToken_isUnauthorizedWithProblemDetailsAndBearerChallenge() {
        MvcTestResult result = mvc.get().uri(VERIFY).exchange();

        assertThat(result).hasStatus(HttpStatus.UNAUTHORIZED).hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(result).bodyJson().extractingPath("$.errorCode").isEqualTo("UNAUTHENTICATED");
        assertThat(result.getResponse().getHeader(HttpHeaders.WWW_AUTHENTICATE)).startsWith("Bearer");
        verifyNoInteractions(verifyAuditChainService);
    }

    @Test
    void withoutAuditRead_isForbidden() {
        MvcTestResult result = verifyAs(
                TestTokens.forUser(TestTokens.ACCOUNT_ADMIN_USER).roles("ACCOUNT_ADMIN").sign());

        assertThat(result).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(result).bodyJson().extractingPath("$.errorCode").isEqualTo("FORBIDDEN");
        verifyNoInteractions(verifyAuditChainService);
    }

    @Test
    void tokensThatFailValidation_areUnauthorized() {
        assertThat(verifyAs(TestTokens.forUser(TestTokens.AUDITOR_USER).roles("AUDIT_READ")
                .audience("account-service").sign())).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(verifyAs(TestTokens.forUser(TestTokens.AUDITOR_USER).roles("AUDIT_READ")
                .issuer("https://keycloak.test/realms/other").sign())).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(verifyAs(TestTokens.forUser(TestTokens.AUDITOR_USER).roles("AUDIT_READ")
                .expiredAt(Instant.now().minusSeconds(600)).sign())).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(verifyAs(TestTokens.forUser(TestTokens.AUDITOR_USER).roles("AUDIT_READ")
                .signedByStranger().sign())).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(verifyAs(TestTokens.forUser("system:audit").roles("AUDIT_READ").sign()))
                .hasStatus(HttpStatus.UNAUTHORIZED);
        verifyNoInteractions(verifyAuditChainService);
    }

    @Test
    void apiDocumentation_isNotPublicByDefault() {
        assertThat(mvc.get().uri("/v3/api-docs").exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    private MvcTestResult verifyAs(String token) {
        return mvc.get().uri(VERIFY).header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(token)).exchange();
    }
}
