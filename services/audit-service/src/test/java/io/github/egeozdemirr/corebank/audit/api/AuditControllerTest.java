package io.github.egeozdemirr.corebank.audit.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import io.github.egeozdemirr.corebank.audit.application.AuditReader;
import io.github.egeozdemirr.corebank.audit.application.AuditRecordFilter;
import io.github.egeozdemirr.corebank.audit.application.AuditRecordList;
import io.github.egeozdemirr.corebank.audit.application.AuditRecordQuery;
import io.github.egeozdemirr.corebank.audit.application.AuditRecordView;
import io.github.egeozdemirr.corebank.audit.application.PageQuery;
import io.github.egeozdemirr.corebank.audit.application.PageResult;
import io.github.egeozdemirr.corebank.audit.application.ReadAuditRecordsService;
import io.github.egeozdemirr.corebank.audit.application.SubjectIndexNotBuiltException;
import io.github.egeozdemirr.corebank.audit.application.VerifyAuditChainService;
import io.github.egeozdemirr.corebank.audit.application.VerifySubjectIndexService;
import io.github.egeozdemirr.corebank.audit.domain.subject.Deviation;
import io.github.egeozdemirr.corebank.audit.domain.subject.Subject;
import io.github.egeozdemirr.corebank.audit.domain.subject.SubjectIndexVerification;
import io.github.egeozdemirr.corebank.audit.domain.subject.SubjectType;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import io.github.egeozdemirr.corebank.audit.domain.trail.ChainHead;
import io.github.egeozdemirr.corebank.audit.domain.trail.EncryptedPayload;
import io.github.egeozdemirr.corebank.audit.domain.verification.BreakReason;
import io.github.egeozdemirr.corebank.audit.domain.verification.ChainBreak;
import io.github.egeozdemirr.corebank.audit.domain.verification.ChainVerification;
import io.github.egeozdemirr.corebank.audit.domain.viewing.ReadReason;
import io.github.egeozdemirr.corebank.audit.support.TestEvents;
import io.github.egeozdemirr.corebank.audit.support.TestTokens;
import io.github.egeozdemirr.corebank.audit.support.WebSecurityTestConfiguration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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
    private static final UUID CASE_ID = UUID.fromString("5d0c8f1a-0000-4000-8000-0000000000ca");
    private static final String RECORDS = "/audit/records";
    private static final String SAMPLING = "?reason=AUDIT_SAMPLING";

    @Autowired
    private MockMvcTester mvc;

    @MockitoBean
    private VerifyAuditChainService verifyAuditChainService;

    @MockitoBean
    private VerifySubjectIndexService verifySubjectIndexService;

    @MockitoBean
    private ReadAuditRecordsService readAuditRecordsService;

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

    /** itgc-controls checks the chain (ADR-0033); what the records say is for auditors. */
    @Test
    void theCollectorVerifiesTheChainAndItsIndex_butReadsNoRecord() {
        given(verifyAuditChainService.verify()).willReturn(ChainVerification.valid(0));
        String collector = TestTokens.forUser("itgc-collector").roles("ITGC_COLLECTOR").sign();

        assertThat(verifyAs(collector)).hasStatus(HttpStatus.OK);
        assertThat(verifySubjectsAs(collector)).hasStatus(HttpStatus.OK);
        assertThat(recordsAs(collector, "")).hasStatus(HttpStatus.FORBIDDEN);
        verifyNoInteractions(readAuditRecordsService);
    }

    @Test
    void anIndexThatDiffers_isReportedWithStatusOk_andErasedMessagesApart() {
        given(verifySubjectIndexService.verify()).willReturn(Optional.of(new SubjectIndexVerification(2, 40,
                new Deviation(3, OptionalLong.of(7)), Deviation.NONE, new Deviation(1, OptionalLong.of(9)),
                Map.of(5, 4L, 1, 10L))));

        assertThat(verifySubjectsAs(TestTokens.auditor())).hasStatusOk().bodyJson().isStrictlyEqualTo("""
                {"status":"DIFFERS","generation":2,"checkedRecords":40,
                 "missing":{"count":3,"firstSequenceNumber":7},"unfounded":{"count":0,"firstSequenceNumber":null},
                 "unreadable":{"count":1,"firstSequenceNumber":9},
                 "erased":[{"keyId":1,"records":10},{"keyId":5,"records":4}]}""");
    }

    @Test
    void anIndexThatIsNotBuiltYet_isNeitherRightNorWrong() {
        given(verifySubjectIndexService.verify()).willReturn(Optional.empty());

        assertThat(verifySubjectsAs(TestTokens.auditor())).hasStatusOk().bodyJson()
                .extractingPath("$.status").isEqualTo("NOT_BUILT");
    }

    @Test
    void theIndexCheck_isForAuditorsAndTheCollectorOnly() {
        assertThat(verifySubjectsAs(TestTokens.forUser(TestTokens.ACCOUNT_ADMIN_USER).roles("ACCOUNT_ADMIN").sign()))
                .hasStatus(HttpStatus.FORBIDDEN);
        verifyNoInteractions(verifySubjectIndexService);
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
    void records_areListedWithTheMaskedMessageAsJson() {
        AuditRecord record = auditRecord();
        given(readAuditRecordsService.read(
                new AuditRecordQuery(new AuditRecordFilter("corr-1", "TransferPosted",
                        new Subject(SubjectType.CASE, CASE_ID)), new PageQuery(1, 5),
                        OptionalLong.of(9)),
                new AuditReader(TestTokens.AUDITOR_USER, ReadReason.INVESTIGATION, "corr-of-the-read")))
                .willReturn(new AuditRecordList(new PageResult<>(List.of(new AuditRecordView(record,
                        "{\"payload\":{\"sourceIban\":\"TR** **** **** **** **** ** 1234\"}}")), 1, 5, 6), 9,
                        OptionalLong.of(2)));

        MvcTestResult result = mvc.get().uri(RECORDS
                        + "?reason=INVESTIGATION&correlationId=corr-1&eventType=TransferPosted"
                        + "&subjectType=CASE&subjectId=" + CASE_ID + "&upTo=9&page=1&size=5")
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(TestTokens.auditor()))
                .header("X-Correlation-Id", "corr-of-the-read").exchange();

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.records[0].sequenceNumber").isEqualTo(3);
        assertThat(result).bodyJson().extractingPath("$.records[0].eventType").isEqualTo("TransferPosted");
        assertThat(result).bodyJson().extractingPath("$.records[0].hashFormat")
                .isEqualTo("corebank-audit-chain/v2");
        assertThat(result).bodyJson().extractingPath("$.records[0].messageReadable").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.records[0].message.payload.sourceIban")
                .isEqualTo("TR** **** **** **** **** ** 1234");
        assertThat(result).bodyJson().extractingPath("$.totalRecords").isEqualTo(6);
        assertThat(result).bodyJson().extractingPath("$.upTo").isEqualTo(9);
        assertThat(result).bodyJson().extractingPath("$.unindexedRecords").isEqualTo(2);
    }

    @Test
    void unreadableMessage_isNull() {
        given(readAuditRecordsService.read(any(), any())).willReturn(new AuditRecordList(
                new PageResult<>(List.of(new AuditRecordView(auditRecord(), null)), 0, 20, 1), 3,
                OptionalLong.empty()));

        MvcTestResult result = recordsAs(TestTokens.auditor(), SAMPLING);

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.records[0].messageReadable").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.records[0].message").isNull();
    }

    @Test
    void invalidFilterOrPaging_isAnInvalidRequest() {
        List.of("&correlationId=bad%20value%3C", "&eventType=Transfer_Posted", "&page=-1", "&size=0", "&size=101",
                        "&upTo=-1", "&subjectType=CASE", "&subjectId=" + CASE_ID,
                        "&subjectType=LOGIN&subjectId=" + CASE_ID, "&subjectType=CASE&subjectId=1-1-1-1-1",
                        "&subjectType=CASE&subjectId=")
                .forEach(query -> assertThat(recordsAs(TestTokens.auditor(), SAMPLING + query))
                        .as(query).hasStatus(HttpStatus.BAD_REQUEST)
                        .bodyJson().extractingPath("$.errorCode").isEqualTo(GlobalExceptionHandler.INVALID_REQUEST));
        verifyNoInteractions(readAuditRecordsService);
    }

    @Test
    void aSearchBeforeItsIndexIsBuilt_isUnavailable_notEmpty() {
        given(readAuditRecordsService.read(any(), any())).willThrow(new SubjectIndexNotBuiltException());

        assertThat(recordsAs(TestTokens.auditor(), SAMPLING + "&subjectType=CASE&subjectId=" + CASE_ID))
                .hasStatus(HttpStatus.SERVICE_UNAVAILABLE)
                .bodyJson().extractingPath("$.errorCode").isEqualTo("SUBJECT_INDEX_NOT_BUILT");
    }

    /** Nothing is listed without a reason of the list; free text could name a person. */
    @Test
    void recordsWithoutAKnownReason_areNotListed() {
        List.of("", "?reason=", "?reason=curiosity", "?reason=audit_sampling")
                .forEach(query -> assertThat(recordsAs(TestTokens.auditor(), query))
                        .as(query).hasStatus(HttpStatus.BAD_REQUEST)
                        .bodyJson().extractingPath("$.errorCode").isEqualTo(GlobalExceptionHandler.INVALID_REQUEST));
        verifyNoInteractions(readAuditRecordsService);
    }

    /** Called without the gateway, or with an id it would refuse: the read is recorded under a new correlation id. */
    @Test
    void readWithoutAUsableCorrelationId_getsOne() {
        given(readAuditRecordsService.read(any(), any()))
                .willReturn(new AuditRecordList(new PageResult<>(List.of(), 0, 20, 0), 0, OptionalLong.empty()));

        assertThat(recordsAs(TestTokens.auditor(), SAMPLING)).hasStatusOk();
        assertThat(mvc.get().uri(RECORDS + SAMPLING).header("X-Correlation-Id", "not valid!")
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(TestTokens.auditor())).exchange()).hasStatusOk();

        ArgumentCaptor<AuditReader> readers = ArgumentCaptor.captor();
        verify(readAuditRecordsService, times(2)).read(any(), readers.capture());
        assertThat(readers.getAllValues()).extracting(AuditReader::correlationId).doesNotHaveDuplicates()
                .allSatisfy(id -> assertThat(UUID.fromString(id)).isNotNull());
    }

    @Test
    void records_needAuditRead() {
        assertThat(recordsAs(TestTokens.forUser(TestTokens.ACCOUNT_ADMIN_USER).roles("ACCOUNT_ADMIN").sign(), ""))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.get().uri(RECORDS).exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
        verifyNoInteractions(readAuditRecordsService);
    }

    @Test
    void apiDocumentation_isNotPublicByDefault() {
        assertThat(mvc.get().uri("/v3/api-docs").exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    private MvcTestResult recordsAs(String token, String query) {
        return mvc.get().uri(RECORDS + query).header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(token)).exchange();
    }

    private static AuditRecord auditRecord() {
        return new AuditRecord(3, TestEvents.envelope(UUID.randomUUID()), new EncryptedPayload(new byte[] {1}),
                Instant.parse("2026-12-08T10:00:00Z"), ChainHead.GENESIS.hash(), ChainHead.GENESIS.hash());
    }

    private MvcTestResult verifySubjectsAs(String token) {
        return mvc.get().uri("/audit/subjects/verify")
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(token)).exchange();
    }

    private MvcTestResult verifyAs(String token) {
        return mvc.get().uri(VERIFY).header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(token)).exchange();
    }
}
