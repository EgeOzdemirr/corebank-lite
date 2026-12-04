package io.github.egeozdemirr.corebank.audit.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

import io.github.egeozdemirr.corebank.audit.application.VerifyAuditChainService;
import io.github.egeozdemirr.corebank.audit.domain.verification.BreakReason;
import io.github.egeozdemirr.corebank.audit.domain.verification.ChainBreak;
import io.github.egeozdemirr.corebank.audit.domain.verification.ChainVerification;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

@WebMvcTest(AuditController.class)
class AuditControllerTest {

    private static final String VERIFY = "/audit/verify";

    @Autowired
    private MockMvcTester mvc;

    @MockitoBean
    private VerifyAuditChainService verifyAuditChainService;

    @Test
    void validChain_isReportedWithTheVerifiedCount() {
        given(verifyAuditChainService.verify()).willReturn(ChainVerification.valid(42));

        MvcTestResult result = mvc.get().uri(VERIFY).exchange();

        assertThat(result).hasStatusOk().bodyJson().isLenientlyEqualTo("""
                {"status":"VALID","verifiedRecords":42,"firstBrokenSequenceNumber":null,"breakReason":null}""");
    }

    /** A broken chain is a finding, not a failed request. */
    @Test
    void brokenChain_isReportedWithStatusOkAndTheFirstBreak() {
        given(verifyAuditChainService.verify()).willReturn(
                ChainVerification.broken(6, new ChainBreak(7, BreakReason.RECORD_HASH_MISMATCH)));

        MvcTestResult result = mvc.get().uri(VERIFY).exchange();

        assertThat(result).hasStatusOk().bodyJson().isLenientlyEqualTo("""
                {"status":"BROKEN","verifiedRecords":6,"firstBrokenSequenceNumber":7,
                 "breakReason":"RECORD_HASH_MISMATCH"}""");
    }

    @Test
    void unexpectedError_isAProblemWithoutDetails() {
        given(verifyAuditChainService.verify()).willThrow(new IllegalStateException("connection refused"));

        MvcTestResult result = mvc.get().uri(VERIFY).exchange();

        assertThat(result).hasStatus(HttpStatus.INTERNAL_SERVER_ERROR).bodyJson()
                .extractingPath("$.errorCode").isEqualTo(GlobalExceptionHandler.INTERNAL_ERROR);
        assertThat(result).bodyText().doesNotContain("connection refused");
    }

    @Test
    void unsupportedMethod_isAnInvalidRequest() {
        MvcTestResult result = mvc.post().uri(VERIFY).exchange();

        assertThat(result).hasStatus(HttpStatus.METHOD_NOT_ALLOWED).bodyJson()
                .extractingPath("$.errorCode").isEqualTo(GlobalExceptionHandler.INVALID_REQUEST);
    }
}
