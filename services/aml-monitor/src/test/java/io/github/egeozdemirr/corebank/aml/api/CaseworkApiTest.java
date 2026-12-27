package io.github.egeozdemirr.corebank.aml.api;

import static io.github.egeozdemirr.corebank.aml.support.TestCasework.ANALYST;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.COLLEAGUE;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.NOW;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.PARTIES;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.SUPERVISOR;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.TEXT;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.account;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.alertOn;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.heldBy;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.keptPartiesOf;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.sanctionsAlertOn;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.application.AmlView;
import io.github.egeozdemirr.corebank.aml.application.CaseAlerts;
import io.github.egeozdemirr.corebank.aml.application.CheckNoteService;
import io.github.egeozdemirr.corebank.aml.application.CollectRepeatsService;
import io.github.egeozdemirr.corebank.aml.application.DecideClosureService;
import io.github.egeozdemirr.corebank.aml.application.DismissAlertService;
import io.github.egeozdemirr.corebank.aml.application.DraftReportService;
import io.github.egeozdemirr.corebank.aml.application.GatherEvidenceService;
import io.github.egeozdemirr.corebank.aml.application.KeepEvidenceService;
import io.github.egeozdemirr.corebank.aml.application.ReadCaseworkService;
import io.github.egeozdemirr.corebank.aml.application.ReadEvidencePackService;
import io.github.egeozdemirr.corebank.aml.application.RecordCaseStepService;
import io.github.egeozdemirr.corebank.aml.application.RecordPartyNameRefusalService;
import io.github.egeozdemirr.corebank.aml.application.RecordViewService;
import io.github.egeozdemirr.corebank.aml.application.RevealCaseDataService;
import io.github.egeozdemirr.corebank.aml.application.RevealEvidenceKeyService;
import io.github.egeozdemirr.corebank.aml.application.ReviewDismissalService;
import io.github.egeozdemirr.corebank.aml.application.ViewedItems.Resource;
import io.github.egeozdemirr.corebank.aml.application.WorkCaseService;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.casework.ReportDraft;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriagedAlert;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePart;
import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerId;
import io.github.egeozdemirr.corebank.aml.domain.staff.PartyNameCheck;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import io.github.egeozdemirr.corebank.aml.domain.viewing.ViewReason;
import io.github.egeozdemirr.corebank.aml.infrastructure.security.SecurityConfig;
import io.github.egeozdemirr.corebank.aml.support.ConfiguredNameMatching;
import io.github.egeozdemirr.corebank.aml.support.InMemoryCasework;
import io.github.egeozdemirr.corebank.aml.support.InMemoryEvidence;
import io.github.egeozdemirr.corebank.aml.support.RecordedViews;
import io.github.egeozdemirr.corebank.aml.support.TestTokenConfiguration;
import io.github.egeozdemirr.corebank.aml.support.TestTokens;
import io.github.egeozdemirr.corebank.evidence.Sha256;
import io.github.egeozdemirr.corebank.security.ProblemDetailSecurityHandler;
import io.github.egeozdemirr.corebank.security.TokenProperties;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Triage and cases over HTTP with the production security rules (ADR-0032): analysts dismiss and work, supervisors who
 * did not work on a case decide on it, nobody else gets in, and no reply or log line contains a note.
 */
@WebMvcTest({AlertController.class, DismissalReviewController.class, CaseController.class,
    CaseClosureController.class, CaseDataRevealController.class, ReportDraftController.class,
    EvidencePackController.class})
@Import(CaseworkApiTest.Configuration.class)
@ExtendWith(OutputCaptureExtension.class)
class CaseworkApiTest {

    private static final String ALERTS = "/api/v1/aml/alerts";
    private static final String CASES = "/api/v1/aml/cases";
    private static final String REVIEWS = "/api/v1/aml/dismissal-reviews";
    private static final String DISMISSAL = "{\"reasonCode\":\"EXPECTED_ACTIVITY\",\"note\":\"" + TEXT + "\"}";
    private static final String PROPOSAL = "{\"outcome\":\"FALSE_POSITIVE\",\"reasonCode\":\"EXPECTED_ACTIVITY\","
            + "\"note\":\"" + TEXT + "\"}";
    private static final String ANALYST_TOKEN = TestTokens.staff(ANALYST.value(), "AML_ANALYST");
    private static final String SUPERVISOR_TOKEN = TestTokens.staff(SUPERVISOR.value(), "AML_SUPERVISOR");

    private static final String AUDITOR_TOKEN = TestTokens.staff("auditor-1", "AUDIT_READ");
    private static final String REASON = "{\"reasonCode\":\"DECISION_REVIEW\"}";

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private InMemoryCasework casework;

    @Autowired
    private InMemoryEvidence evidence;

    @Autowired
    private RecordedViews views;

    @BeforeEach
    void emptyQueue() {
        casework.clear();
        views.clear();
    }

    @Test
    void theQueue_isReadInPages_andAnAlertShowsWhatTriggeredIt() {
        casework.store(alertOn(account()));
        TriagedAlert second = sanctionsAlertOn(account(), "SDN-1001");
        casework.store(second);

        MvcTestResult page = get(ALERTS + "?status=NEW&page=1&size=1", ANALYST_TOKEN);
        MvcTestResult detail = get(ALERTS + "/" + second.id(), SUPERVISOR_TOKEN);

        assertThat(page).hasStatusOk().bodyJson().extractingPath("$.items[0].alertId")
                .isEqualTo(second.id().toString());
        assertThat(page).bodyJson().extractingPath("$.totalItems").isEqualTo(2);
        assertThat(detail).hasStatusOk().bodyJson().extractingPath("$.summary.ruleVersion").isEqualTo(1);
        assertThat(detail).bodyJson().extractingPath("$.transferIds[0]")
                .isEqualTo(second.alert().transfers().getFirst().toString());
        assertThat(detail).bodyJson().extractingPath("$.sanctionsMatch.listEntryId").isEqualTo("SDN-1001");
        assertThat(detail).bodyJson().extractingPath("$.summary.totalAmount.amount")
                .as("a string, which keeps its places in a browser")
                .isEqualTo(second.alert().totalAmount().amount().toPlainString());
        assertThat(detail).bodyJson().extractingPath("$.summary.score")
                .isEqualTo(second.alert().score().value().toPlainString());
        assertThat(get(ALERTS + "?status=NEW&size=101", ANALYST_TOKEN)).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(get(ALERTS + "/" + UUID.randomUUID(), ANALYST_TOKEN)).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void aDismissal_takesAReasonAndANote_andTheAnalystIsNotToldItIsSampled() {
        casework.sampleNext(true);
        AlertId alert = casework.store(alertOn(account()));

        MvcTestResult dismissed = post(ALERTS + "/" + alert + "/dismissal", DISMISSAL, ANALYST_TOKEN);

        assertThat(dismissed).hasStatusOk().bodyJson().extractingPath("$.dismissedBy").isEqualTo(ANALYST.value());
        assertThat(dismissed).bodyText().doesNotContain(TEXT).doesNotContainIgnoringCase("sampl");
        assertThat(get(ALERTS + "/" + alert, ANALYST_TOKEN)).bodyText().doesNotContainIgnoringCase("sampl");
        assertThat(get(REVIEWS, ANALYST_TOKEN)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(get(REVIEWS, SUPERVISOR_TOKEN)).hasStatusOk().bodyJson()
                .extractingPath("$.items[0].dismissal.reasonCode").isEqualTo("EXPECTED_ACTIVITY");
        assertThat(post(ALERTS + "/" + alert + "/dismissal-review", "{\"verdict\":\"UPHELD\"}", SUPERVISOR_TOKEN))
                .hasStatusOk().bodyJson().extractingPath("$.reviewedBy").isEqualTo(SUPERVISOR.value());
    }

    @Test
    void aSanctionsAlert_isNotDismissed_andANoteWithAnIbanIsNotTaken() {
        AlertId sanctions = casework.store(sanctionsAlertOn(account(), "SDN-1001"));
        AlertId other = casework.store(alertOn(account()));

        assertThat(post(ALERTS + "/" + sanctions + "/dismissal", DISMISSAL, ANALYST_TOKEN))
                .hasStatus(HttpStatus.UNPROCESSABLE_CONTENT).bodyJson().extractingPath("$.errorCode")
                .isEqualTo("SANCTIONS_ALERT_NEEDS_CASE");
        MvcTestResult refused = post(ALERTS + "/" + other + "/dismissal",
                DISMISSAL.replace("The customer", "TR330999990519786457841326"), ANALYST_TOKEN);
        assertThat(refused).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT).bodyJson().extractingPath("$.errorCode")
                .isEqualTo("NOTE_NAMES_PERSONAL_NUMBER");
        assertThat(refused).bodyText().doesNotContain("TR3309");
        assertThat(post(ALERTS + "/" + other + "/dismissal", "{\"note\":\"" + TEXT + "\"}", ANALYST_TOKEN))
                .hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void aCase_goesFromItsAlertToASecondPersonsApproval(CapturedOutput output) {
        String location = openCase();

        assertThat(post(location + "/assignment", "", ANALYST_TOKEN)).hasStatusOk();
        assertThat(post(location + "/notes", "{\"note\":\"" + TEXT + "\"}", ANALYST_TOKEN)).hasStatusOk();
        assertThat(post(location + "/closure-proposal", PROPOSAL, ANALYST_TOKEN)).hasStatusOk().bodyJson()
                .extractingPath("$.status").isEqualTo("PENDING_CLOSURE");
        MvcTestResult closed = post(location + "/closure-approval", "{\"version\":4}", SUPERVISOR_TOKEN);
        assertThat(closed).hasStatusOk().bodyJson().extractingPath("$.closure.closedBy")
                .isEqualTo(SUPERVISOR.value());

        MvcTestResult file = get(location, SUPERVISOR_TOKEN);
        assertThat(file).hasStatusOk().bodyJson().extractingPath("$.steps.length()").isEqualTo(5);
        assertThat(file).bodyJson().extractingPath("$.steps[4].action").isEqualTo("CLOSED");
        assertThat(file).bodyText().doesNotContain(TEXT);
        assertThat(get(CASES + "?status=CLOSED", ANALYST_TOKEN)).hasStatusOk().bodyJson()
                .extractingPath("$.totalItems").isEqualTo(1);
        assertThat(output).contains("changed by " + ANALYST.value()).doesNotContain(TEXT);
    }

    @Test
    void aSupervisor_sendsACaseBack_withAReason() {
        String location = openCase();
        post(location + "/assignment", "", ANALYST_TOKEN);
        post(location + "/closure-proposal", PROPOSAL, ANALYST_TOKEN);
        String body = "{\"version\":3,\"reasonCode\":\"INSUFFICIENT_EVIDENCE\",\"note\":\"" + TEXT + "\"}";

        assertThat(post(location + "/closure-return", body.replace("3", "2"), SUPERVISOR_TOKEN))
                .hasStatus(HttpStatus.CONFLICT).bodyJson().extractingPath("$.errorCode").isEqualTo("CASE_CHANGED");
        assertThat(post(location + "/closure-return", body, SUPERVISOR_TOKEN)).hasStatusOk().bodyJson()
                .extractingPath("$.status").isEqualTo("UNDER_REVIEW");
        AlertId another = casework.store(alertOn(casework.changes().getFirst().after().account()));
        assertThat(post(location + "/alerts", "{\"alertId\":\"" + another + "\"}", ANALYST_TOKEN)).hasStatusOk();
    }

    @Test
    void aClosureOverUndecidedAlerts_isRefused_andTheAnswerListsThem() {
        CustomerId customer = new CustomerId(UUID.randomUUID());
        String location = openCase(heldBy(customer, alertOn(account())));
        post(location + "/assignment", "", ANALYST_TOKEN);
        post(location + "/closure-proposal", PROPOSAL, ANALYST_TOKEN);
        AlertId undecided = casework.store(heldBy(customer, alertOn(account())));

        MvcTestResult refused = post(location + "/closure-approval", "{\"version\":3}", SUPERVISOR_TOKEN);

        assertThat(refused).hasStatus(HttpStatus.CONFLICT).bodyJson().extractingPath("$.errorCode")
                .isEqualTo("CUSTOMER_HAS_UNDECIDED_ALERTS");
        assertThat(refused).bodyJson().extractingPath("$.undecidedAlertIds[0]").isEqualTo(undecided.toString());
        assertThat(refused).bodyJson().extractingPath("$.undecidedAlertCount").isEqualTo(1);
        MvcTestResult listed = get(location + "/undecided-alerts", SUPERVISOR_TOKEN);
        assertThat(listed).hasStatusOk().bodyJson().extractingPath("$.items[0].alertId")
                .isEqualTo(undecided.toString());
        assertThat(listed).bodyJson().extractingPath("$.items[0].customerId").isEqualTo(customer.value().toString());
        assertThat(get(location, ANALYST_TOKEN)).bodyJson().extractingPath("$.summary.customerId")
                .isEqualTo(customer.value().toString());
        assertThat(get(location + "/undecided-alerts", AUDITOR_TOKEN)).hasStatus(HttpStatus.FORBIDDEN);
    }

    @Test
    void aNoteThatNamesAParty_isRefused_andTheNameRepeatedNowhere(CapturedOutput output) {
        TriagedAlert alert = alertOn(account());
        casework.store(alert);
        casework.keepParties(keptPartiesOf(alert));
        String name = PARTIES.beneficiaryName().value();

        MvcTestResult refused = post(ALERTS + "/" + alert.id() + "/dismissal", DISMISSAL.replace(TEXT,
                "The sale contract names " + name + " as the seller."), ANALYST_TOKEN);

        assertThat(refused).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT).bodyJson().extractingPath("$.errorCode")
                .isEqualTo("NOTE_NAMES_PARTY");
        assertThat(refused).bodyText().doesNotContainIgnoringCase(name);
        assertThat(output).contains("NOTE_NAMES_PARTY").doesNotContain(name);
        assertThat(casework.notes()).isEmpty();
    }

    @Test
    void anAuditorsOtherReasons_areRefusedForEveryNote() {
        AlertId alert = casework.store(alertOn(account()));
        post(ALERTS + "/" + alert + "/dismissal", DISMISSAL, ANALYST_TOKEN);

        for (String notes : List.of(openCase() + "/note-reveals", ALERTS + "/" + alert + "/dismissal-note-reveals")) {
            assertThat(post(notes, REASON, AUDITOR_TOKEN)).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT).bodyJson()
                    .extractingPath("$.errorCode").isEqualTo("AUDIT_REASON_REQUIRED");
            assertThat(post(notes, "{\"reasonCode\":\"AUDIT_SAMPLING\"}", AUDITOR_TOKEN)).hasStatusOk();
        }
        assertThat(casework.reveals()).hasSize(2);
    }

    @Test
    void aClosedCasesEvidence_isDownloadedByStaffAndAuditors(CapturedOutput output) {
        String location = openCase();
        post(location + "/assignment", "", ANALYST_TOKEN);
        post(location + "/closure-proposal", PROPOSAL, ANALYST_TOKEN);
        assertThat(get(location + "/evidence-pack", AUDITOR_TOKEN)).hasStatus(HttpStatus.NOT_FOUND).bodyJson()
                .extractingPath("$.errorCode").isEqualTo("EVIDENCE_PACK_NOT_FOUND");
        post(location + "/closure-approval", "{\"version\":3}", SUPERVISOR_TOKEN);

        for (String reader : List.of(ANALYST_TOKEN, SUPERVISOR_TOKEN, AUDITOR_TOKEN)) {
            MvcTestResult pack = get(location + "/evidence-pack", reader);
            assertThat(pack).hasStatusOk().hasContentType("application/zip");
            assertThat(pack).headers().hasValue(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"case-"
                    + location.substring(location.lastIndexOf('/') + 1) + ".zip\"");
            assertThat(pack).headers().hasValue(EvidencePackController.MANIFEST_DIGEST,
                    Sha256.hexOf(pack.getResponse().getContentAsByteArray()));
        }
        assertThat(get(location + "/evidence-pack", TestTokens.staff("staff-1", "TRANSFER_APPROVE")))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(output).contains("read by auditor-1");
    }

    /** Each key goes to whoever may open the same data in the case (ADR-0030, ADR-0034). */
    @Test
    void aClosedCasesEvidenceKeys_areGivenForAReason_andAuditorsGetTheNotesOnly(CapturedOutput output) {
        String location = openCase();
        post(location + "/assignment", "", ANALYST_TOKEN);
        post(location + "/closure-proposal", PROPOSAL, ANALYST_TOKEN);
        String notes = location + "/evidence-notes-key-reveals";
        String parties = location + "/evidence-parties-key-reveals";
        assertThat(post(notes, REASON, SUPERVISOR_TOKEN)).hasStatus(HttpStatus.NOT_FOUND);
        post(location + "/closure-approval", "{\"version\":3}", SUPERVISOR_TOKEN);

        for (String reveals : List.of(notes, parties)) {
            MvcTestResult given = post(reveals, REASON, SUPERVISOR_TOKEN);
            assertThat(given).hasStatusOk().bodyJson().extractingPath("$.key").asString().matches("[0-9a-f]{64}");
            assertThat(given).headers().hasValue(HttpHeaders.CACHE_CONTROL,
                    "no-cache, no-store, max-age=0, must-revalidate");
            assertThat(post(reveals, REASON, ANALYST_TOKEN)).hasStatusOk();
            assertThat(post(reveals, "{}", SUPERVISOR_TOKEN)).hasStatus(HttpStatus.BAD_REQUEST);
        }

        String auditSample = "{\"reasonCode\":\"AUDIT_SAMPLING\"}";
        assertThat(post(notes, auditSample, AUDITOR_TOKEN)).hasStatusOk().bodyJson().extractingPath("$.part")
                .isEqualTo("NOTES");
        assertThat(post(notes, "{\"reasonCode\":\"INVESTIGATION\"}", AUDITOR_TOKEN))
                .hasStatus(HttpStatus.UNPROCESSABLE_CONTENT).bodyJson().extractingPath("$.errorCode")
                .isEqualTo("AUDIT_REASON_REQUIRED");
        assertThat(post(parties, auditSample, AUDITOR_TOKEN)).hasStatus(HttpStatus.FORBIDDEN);

        evidence.loseKeys(EvidencePart.PARTIES);
        assertThat(post(parties, REASON, SUPERVISOR_TOKEN)).hasStatus(HttpStatus.CONFLICT).bodyJson()
                .extractingPath("$.errorCode").isEqualTo("EVIDENCE_KEY_NOT_KEPT");
        assertThat(post(notes, REASON, SUPERVISOR_TOKEN)).hasStatusOk();
        assertThat(output).contains("given to " + ANALYST.value(), "Evidence key NOTES");
    }

    /** Someone who holds both roles still cannot approve a case they worked on. */
    @Test
    void bothRoles_doNotMakeASecondPerson() {
        String both = TestTokens.staff(ANALYST.value(), "AML_ANALYST", "AML_SUPERVISOR");
        String location = openCase();
        post(location + "/assignment", "", ANALYST_TOKEN);
        post(location + "/closure-proposal", PROPOSAL, ANALYST_TOKEN);

        assertThat(post(location + "/closure-approval", "{\"version\":3}", both)).hasStatus(HttpStatus.FORBIDDEN)
                .bodyJson().extractingPath("$.errorCode").isEqualTo("CASE_SELF_APPROVAL");
    }

    /** Notes, parties and keys are opened by a person who answers for the reason, never by a machine (ADR-0033). */
    @ParameterizedTest
    @ValueSource(strings = {CASES + "/{id}/note-reveals", CASES + "/{id}/party-reveals",
        CASES + "/{id}/evidence-notes-key-reveals", CASES + "/{id}/evidence-parties-key-reveals",
        ALERTS + "/{id}/dismissal-note-reveals"})
    void aServiceAccount_opensNothing_whateverRolesItHolds(String path) {
        String machine = TestTokens.serviceAccount("a-service", "AUDIT_READ", "AML_ANALYST", "AML_SUPERVISOR");
        String reveal = path.replace("{id}", UUID.randomUUID().toString());

        assertThat(post(reveal, REASON, machine)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(post(reveal, REASON, ANALYST_TOKEN).getResponse().getStatus())
                .as("a person gets past the security rules, as far as the request or the missing case")
                .isIn(HttpStatus.NOT_FOUND.value(), HttpStatus.BAD_REQUEST.value());
    }

    @ParameterizedTest
    @ValueSource(strings = {CASES + "/{id}/note-reveals", CASES + "/{id}/evidence-notes-key-reveals",
        ALERTS + "/{id}/dismissal-note-reveals"})
    void anAuditorWithTheSameRole_getsAsFarAsTheMissingCase(String path) {
        String reveal = path.replace("{id}", UUID.randomUUID().toString());

        assertThat(post(reveal, "{\"reasonCode\":\"AUDIT_SAMPLING\"}", AUDITOR_TOKEN))
                .hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void aServiceAccount_readsNeitherACaseNorItsEvidencePack() {
        String machine = TestTokens.serviceAccount("a-service", "AUDIT_READ", "AML_ANALYST", "AML_SUPERVISOR");
        String caseFile = CASES + "/" + UUID.randomUUID();

        assertThat(get(caseFile, machine)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(get(caseFile + "/evidence-pack", machine)).hasStatus(HttpStatus.FORBIDDEN);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/dismissal", "/dismissal-review"})
    void nobodyElse_decidesAboutAlerts(String decision) {
        String path = ALERTS + "/" + casework.store(alertOn(account())) + decision;

        assertThat(post(path, "{}", TestTokens.staff("staff-1", "TRANSFER_APPROVE", "ACCOUNT_ADMIN")))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(post(path, "{}", TestTokens.staff("auditor-1", "AUDIT_READ"))).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.post().uri(path).exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(post(path, "{}", "/dismissal".equals(decision) ? SUPERVISOR_TOKEN : ANALYST_TOKEN))
                .hasStatus(HttpStatus.FORBIDDEN);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/closure-approval", "/closure-return"})
    void anAnalyst_decidesOnNoClosure(String decision) {
        assertThat(post(openCase() + decision, "{}", ANALYST_TOKEN)).hasStatus(HttpStatus.FORBIDDEN);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "/alerts", "/assignment", "/notes", "/closure-proposal"})
    void aSupervisor_worksOnNoCase(String step) {
        String path = step.isEmpty() ? CASES : openCase() + step;

        assertThat(post(path, "{}", SUPERVISOR_TOKEN)).hasStatus(HttpStatus.FORBIDDEN);
    }

    @Test
    void anAlertShowsItsPartiesMasked_andWhereTheyStand() {
        TriagedAlert known = alertOn(account());
        casework.store(known);
        casework.keepParties(keptPartiesOf(known));
        AlertId pending = casework.store(alertOn(account()));

        MvcTestResult detail = get(ALERTS + "/" + known.id(), ANALYST_TOKEN);

        assertThat(detail).hasStatusOk().bodyJson().extractingPath("$.parties[0].sourceIban")
                .isEqualTo(PARTIES.sourceIban().masked());
        assertThat(detail).bodyJson().extractingPath("$.parties[0].beneficiaryName")
                .isEqualTo(PARTIES.beneficiaryName().masked());
        assertThat(detail).bodyText().satisfies(CaseworkApiTest::hasNoParty);
        assertThat(get(ALERTS + "/" + pending, ANALYST_TOKEN)).bodyJson().extractingPath("$.parties[0].state")
                .isEqualTo("PENDING");
    }

    @Test
    void parties_areOpenedInFull_byTheAssignedAnalystOrASupervisor(CapturedOutput output) {
        TriagedAlert alert = alertOn(account());
        casework.keepParties(keptPartiesOf(alert));
        String location = openCase(alert);
        String body = "{\"transferId\":\"" + alert.alert().transfers().getFirst()
                + "\",\"reasonCode\":\"INVESTIGATION\"}";

        assertThat(post(location + "/party-reveals", body, ANALYST_TOKEN)).hasStatus(HttpStatus.FORBIDDEN).bodyJson()
                .extractingPath("$.errorCode").isEqualTo("CASE_NOT_ASSIGNED_TO_YOU");
        post(location + "/assignment", "", ANALYST_TOKEN);
        MvcTestResult opened = post(location + "/party-reveals", body, ANALYST_TOKEN);
        assertThat(opened).hasStatusOk().bodyJson().extractingPath("$.sourceIban")
                .isEqualTo(PARTIES.sourceIban().value());
        assertThat(opened).bodyJson().extractingPath("$.beneficiaryName").isEqualTo(PARTIES.beneficiaryName().value());
        assertThat(post(location + "/party-reveals", body, SUPERVISOR_TOKEN)).hasStatusOk();
        assertThat(post(location + "/party-reveals", body, AUDITOR_TOKEN)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(post(location + "/party-reveals", body.replace("INVESTIGATION", "CURIOSITY"), SUPERVISOR_TOKEN))
                .hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(output).contains("opened by " + ANALYST.value() + " for INVESTIGATION");
        assertThat(output.toString()).satisfies(CaseworkApiTest::hasNoParty);
    }

    @Test
    void notes_areOpenedForAReason_byAuditorsToo(CapturedOutput output) {
        String location = openCase();
        post(location + "/assignment", "", ANALYST_TOKEN);
        post(location + "/notes", "{\"note\":\"" + TEXT + "\"}", ANALYST_TOKEN);
        AlertId dismissed = casework.store(alertOn(account()));
        post(ALERTS + "/" + dismissed + "/dismissal", DISMISSAL, ANALYST_TOKEN);
        String colleague = TestTokens.staff(COLLEAGUE.value(), "AML_ANALYST");

        String auditSample = "{\"reasonCode\":\"AUDIT_SAMPLING\"}";
        for (String reader : List.of(ANALYST_TOKEN, SUPERVISOR_TOKEN, AUDITOR_TOKEN)) {
            String reason = AUDITOR_TOKEN.equals(reader) ? auditSample : REASON;
            MvcTestResult notes = post(location + "/note-reveals", reason, reader);
            assertThat(notes).hasStatusOk().bodyJson().extractingPath("$.notes[0].note").isEqualTo(TEXT);
            assertThat(notes).bodyJson().extractingPath("$.notes[0].step").isEqualTo(3);
            assertThat(post(ALERTS + "/" + dismissed + "/dismissal-note-reveals", reason, reader)).hasStatusOk()
                    .bodyJson().extractingPath("$.note").isEqualTo(TEXT);
        }
        assertThat(post(location + "/note-reveals", REASON, colleague)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(post(location + "/note-reveals", "{}", AUDITOR_TOKEN)).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(get(location, AUDITOR_TOKEN)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(casework.reveals()).hasSize(6);
        assertThat(output).doesNotContain(TEXT);
    }

    /** The supervisor reads the draft before approving it; afterwards it names who approved. */
    @Test
    void aReportDraft_isReadFromTheProposalOn_masked_andSaysItIsSimulated() {
        TriagedAlert alert = alertOn(account());
        casework.keepParties(keptPartiesOf(alert));
        String location = openCase(alert);
        post(location + "/assignment", "", ANALYST_TOKEN);
        assertThat(get(location + "/report-draft", ANALYST_TOKEN)).hasStatus(HttpStatus.CONFLICT).bodyJson()
                .extractingPath("$.errorCode").isEqualTo("NO_REPORT_DRAFTED");
        post(location + "/closure-proposal", PROPOSAL.replace("FALSE_POSITIVE", "STR_DRAFTED")
                .replace("EXPECTED_ACTIVITY", "UNEXPLAINED_ACTIVITY"), ANALYST_TOKEN);

        MvcTestResult waiting = get(location + "/report-draft", SUPERVISOR_TOKEN);
        assertThat(waiting).hasStatusOk().bodyJson().extractingPath("$.status").isEqualTo("AWAITING_APPROVAL");
        assertThat(waiting).bodyJson().extractingPath("$.notice").isEqualTo(ReportDraft.NOTICE);
        assertThat(waiting).bodyJson().extractingPath("$.alerts[0].parties[0].targetIban")
                .isEqualTo(PARTIES.targetIban().masked());
        assertThat(waiting).bodyText().doesNotContain(TEXT).satisfies(CaseworkApiTest::hasNoParty);
        post(location + "/closure-approval", "{\"version\":3}", SUPERVISOR_TOKEN);
        assertThat(get(location + "/report-draft", ANALYST_TOKEN)).bodyJson().extractingPath("$.approvedBy")
                .isEqualTo(SUPERVISOR.value());
        assertThat(get(location + "/report-draft", AUDITOR_TOKEN)).hasStatus(HttpStatus.FORBIDDEN);
    }

    /** Whoever has a case in hand is not asked why they look at it, its alerts or its draft (ADR-0038). */
    @Test
    void theAssignedAnalyst_isNotAsked_andEverybodyElseIs() {
        TriagedAlert alert = alertOn(account());
        String location = openCase(alert);
        String colleague = TestTokens.staff(COLLEAGUE.value(), "AML_ANALYST");
        assertReasonRequired(location, ANALYST_TOKEN);
        post(location + "/assignment", "", ANALYST_TOKEN);

        for (String path : List.of(location, location + "/undecided-alerts", ALERTS + "/" + alert.id())) {
            assertThat(getWithoutReason(path, ANALYST_TOKEN)).hasStatusOk();
            assertReasonRequired(path, colleague);
            assertReasonRequired(path, SUPERVISOR_TOKEN);
        }
        assertThat(views.all()).hasSize(3).allSatisfy(view -> {
            assertThat(view.reason()).isEqualTo(ViewReason.ASSIGNED_CASE);
            assertThat(view.viewed()).isEqualTo(new StaffAction(ANALYST, NOW));
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {ALERTS + "?status=NEW", CASES + "?status=OPEN", REVIEWS})
    void everyList_needsAReason(String list) {
        assertReasonRequired(list, SUPERVISOR_TOKEN);
        assertThat(view(list, "DECISION_REVIEW", SUPERVISOR_TOKEN)).hasStatusOk();
        assertThat(views.all()).singleElement().extracting(AmlView::reason).isEqualTo(ViewReason.DECISION_REVIEW);
    }

    /** Whoever says nothing is not told whether the case exists. */
    @Test
    void withoutAReason_aMissingCaseLooksLikeAnyOther() {
        assertReasonRequired(CASES + "/" + UUID.randomUUID(), SUPERVISOR_TOKEN);
        assertReasonRequired(ALERTS + "/" + UUID.randomUUID(), ANALYST_TOKEN);
        assertThat(get(CASES + "/" + UUID.randomUUID(), SUPERVISOR_TOKEN)).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(views.all()).isEmpty();
    }

    /** The assignment is the server's to find, and the sample is the auditors'. */
    @ParameterizedTest
    @ValueSource(strings = {"ASSIGNED_CASE", "AUDIT_SAMPLING", "CURIOSITY", ""})
    void reasonsThatAreNotTheirs_areRefused(String reason) {
        String location = openCase();
        post(location + "/assignment", "", ANALYST_TOKEN);

        assertThat(view(location, reason, ANALYST_TOKEN)).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(view(location, reason, SUPERVISOR_TOKEN)).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(views.all()).isEmpty();
    }

    /** A pack leaves the system, so even the analyst of the case says why, and auditors have one reason. */
    @Test
    void anEvidencePack_isTakenForAReasonByEverybody() {
        String location = openCase();
        post(location + "/assignment", "", ANALYST_TOKEN);
        post(location + "/closure-proposal", PROPOSAL, ANALYST_TOKEN);
        post(location + "/closure-approval", "{\"version\":3}", SUPERVISOR_TOKEN);
        String pack = location + "/evidence-pack";

        for (String reader : List.of(ANALYST_TOKEN, SUPERVISOR_TOKEN, AUDITOR_TOKEN)) {
            assertReasonRequired(pack, reader);
        }
        assertThat(view(pack, "INVESTIGATION", AUDITOR_TOKEN)).hasStatus(HttpStatus.BAD_REQUEST).bodyJson()
                .extractingPath("$.errorCode").isEqualTo("VIEW_REASON_NOT_ALLOWED");
        assertThat(view(pack, "AUDIT_SAMPLING", AUDITOR_TOKEN)).hasStatusOk();
        assertThat(views.all()).singleElement().satisfies(view -> {
            assertThat(view.reason()).isEqualTo(ViewReason.AUDIT_SAMPLING);
            assertThat(view.items().resource()).isEqualTo(Resource.EVIDENCE_PACK);
            assertThat(location).endsWith(view.items().cases().getFirst().toString());
        });
    }

    private void assertReasonRequired(String path, String token) {
        assertThat(getWithoutReason(path, token)).hasStatus(HttpStatus.BAD_REQUEST).bodyJson()
                .extractingPath("$.errorCode").isEqualTo("VIEW_REASON_REQUIRED");
    }

    private MvcTestResult getWithoutReason(String path, String token) {
        return mvc.get().uri(path).header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(token)).exchange();
    }

    private static void hasNoParty(String text) {
        assertThat(text).doesNotContain(PARTIES.sourceIban().value(), PARTIES.targetIban().value(),
                PARTIES.beneficiaryName().value());
    }

    private String openCase() {
        return openCase(alertOn(account()));
    }

    private String openCase(TriagedAlert triaged) {
        AlertId alert = casework.store(triaged);
        MvcTestResult opened = post(CASES, "{\"alertId\":\"" + alert + "\"}", ANALYST_TOKEN);
        assertThat(opened).hasStatus(HttpStatus.CREATED);
        return opened.getResponse().getHeader(HttpHeaders.LOCATION);
    }

    private MvcTestResult get(String path, String token) {
        return view(path, AUDITOR_TOKEN.equals(token) ? "AUDIT_SAMPLING" : "INVESTIGATION", token);
    }

    private MvcTestResult view(String path, String reason, String token) {
        return mvc.get().uri(path).param(ViewerResolver.REASON, reason)
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(token)).exchange();
    }

    private MvcTestResult post(String path, String body, String token) {
        return mvc.post().uri(path).contentType(MediaType.APPLICATION_JSON).content(body)
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(token)).exchange();
    }

    @TestConfiguration
    @EnableConfigurationProperties(TokenProperties.class)
    @Import({SecurityConfig.class, ProblemDetailSecurityHandler.class, TestTokenConfiguration.class,
        ReadCaseworkService.class, DismissAlertService.class, ReviewDismissalService.class, CaseAlerts.class,
        WorkCaseService.class, CollectRepeatsService.class, DecideClosureService.class, RevealCaseDataService.class,
        DraftReportService.class, GatherEvidenceService.class,
        KeepEvidenceService.class, ReadEvidencePackService.class, RevealEvidenceKeyService.class,
        RecordViewService.class, ViewerResolver.class, WebConfig.class, RecordCaseStepService.class,
        CheckNoteService.class})
    static class Configuration {

        @Bean
        RecordPartyNameRefusalService partyNameRefusals() {
            return new RecordPartyNameRefusalService(refusal -> { }, refusal -> { });
        }

        @Bean
        RecordedViews recordedViews() {
            return new RecordedViews();
        }

        @Bean
        InMemoryCasework inMemoryCasework() {
            return new InMemoryCasework();
        }

        @Bean
        PartyNameCheck partyNameCheck() {
            return new PartyNameCheck(new ConfiguredNameMatching().normaliser());
        }

        @Bean
        InMemoryEvidence inMemoryEvidence() {
            return InMemoryEvidence.withKnownRules();
        }

        @Bean
        Clock clock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }
}
