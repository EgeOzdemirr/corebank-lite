package io.github.egeozdemirr.corebank.itgc.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;

import io.github.egeozdemirr.corebank.itgc.application.ControlRunNotFoundException;
import io.github.egeozdemirr.corebank.itgc.application.ControlRunQueryService;
import io.github.egeozdemirr.corebank.itgc.application.ControlRunSummary;
import io.github.egeozdemirr.corebank.itgc.application.FindingState;
import io.github.egeozdemirr.corebank.itgc.application.RunCounts;
import io.github.egeozdemirr.corebank.itgc.application.TrackedFinding;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlOutcome;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlRun;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.infrastructure.security.SecurityConfig;
import io.github.egeozdemirr.corebank.itgc.support.TestRuns;
import io.github.egeozdemirr.corebank.itgc.support.TestTokenConfiguration;
import io.github.egeozdemirr.corebank.itgc.support.TestTokens;
import io.github.egeozdemirr.corebank.security.ProblemDetailSecurityHandler;
import io.github.egeozdemirr.corebank.security.TokenProperties;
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
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** The runs and findings over HTTP with the production security rules. */
@WebMvcTest(ControlRunController.class)
@Import(ControlRunApiTest.Configuration.class)
class ControlRunApiTest {

    private static final String RUNS = "/api/v1/itgc/control-runs";
    private static final String FINDINGS = "/api/v1/itgc/findings";
    private static final String REVIEWER = "ITGC_REVIEWER";
    private static final int DEFAULT_LIMIT = 20;

    @Autowired
    private MockMvcTester mvc;

    @MockitoBean
    private ControlRunQueryService queries;

    private final ControlRun failed = TestRuns.concluded(TestRuns.SOD, TestRuns.FINISHED_AT, TestRuns.conflict(1));
    private final ControlRun withoutSource = TestRuns.withoutSource(TestRuns.SOD, TestRuns.FINISHED_AT);

    @BeforeEach
    void answers() {
        given(queries.latest(null, DEFAULT_LIMIT)).willReturn(List.of(new ControlRunSummary(withoutSource.id(),
                withoutSource.control(), TestRuns.PERIOD, ControlOutcome.SOURCE_UNAVAILABLE,
                UnavailableReason.NO_ANSWER, RunCounts.NONE, new RunCounts(5, 4, 3), withoutSource.startedAt(),
                withoutSource.finishedAt())));
        given(queries.get(failed.id())).willReturn(failed);
        given(queries.get(withoutSource.id())).willReturn(withoutSource);
        given(queries.trackedFindings()).willReturn(List.of(new TrackedFinding(TestRuns.SOD, TestRuns.conflict(1),
                FindingState.RISK_ACCEPTED, true, TestRuns.ACCEPTANCE, TestRuns.FINISHED_AT,
                TestRuns.FINISHED_AT, null)));
    }

    @ParameterizedTest
    @ValueSource(strings = {REVIEWER, "AUDIT_READ"})
    void theReviewerAndAuditors_readTheLatestRuns(String role) {
        assertThat(get(RUNS, role)).hasStatusOk().bodyJson().isStrictlyEqualTo("""
                {"runs": [{"id": "%s", "controlId": "ITGC-SOD-01", "controlVersion": 1, "basis": "sod-matrix v2",
                  "period": {"version": 99, "startsOn": "2026-12-20", "startsAt": "2026-12-19T21:00:00Z",
                             "rationale": "a period for tests"},
                  "beforePeriod": {"populationSize": 5, "findingCount": 4, "acceptedFindingCount": 3},
                  "outcome": "SOURCE_UNAVAILABLE", "unavailableReason": "NO_ANSWER",
                  "verdictOnEmptyPopulation": false, "populationSize": 0, "findingCount": 0, "acceptedFindingCount": 0,
                  "startedAt": "2026-12-24T06:00:00Z", "finishedAt": "2026-12-24T06:00:03Z"}]}"""
                .formatted(withoutSource.id()));
    }

    @Test
    void aRunShowsItsFindingsItsPopulationAndItsSample() {
        assertThat(get(RUNS + "/" + failed.id(), REVIEWER)).hasStatusOk().bodyJson().isLenientlyEqualTo("""
                {"outcome": "NOT_EFFECTIVE", "unavailableReason": null, "population": {"size": 3},
                 "sample": {"seed": "5eed"},
                 "findings": [{"code": "CONFLICTING_ROLES", "subjectId": "id-1", "subjectName": "login1",
                               "matter": "AML_ANALYST + AML_SUPERVISOR"}],
                 "evidence": [{"kind": "NOTE", "subjectId": "id-1", "facts": {"kind": "PERSON"}}]}""")
                .extractingPath("$.sample.items[*].facts.kind").asArray().containsExactly("PERSON", "PERSON");
    }

    @Test
    void aRunWithoutItsSource_showsTheReasonAndNoPopulation() {
        assertThat(get(RUNS + "/" + withoutSource.id(), REVIEWER)).hasStatusOk().bodyJson().isLenientlyEqualTo("""
                {"outcome": "SOURCE_UNAVAILABLE", "unavailableReason": "NO_ANSWER", "population": null,
                 "sample": null, "findings": []}""");
    }

    /** An old verdict on nothing is marked; a run with nothing to test says so and is no missing source. */
    @Test
    void aRunOverNothing_saysWhatItIsWorth() {
        ControlRun old = TestRuns.effectiveOnNothing(TestRuns.SOD, TestRuns.FINISHED_AT);
        ControlRun now = TestRuns.nothingToTest(TestRuns.SOD, TestRuns.FINISHED_AT);
        given(queries.get(old.id())).willReturn(old);
        given(queries.get(now.id())).willReturn(now);

        assertThat(get(RUNS + "/" + old.id(), REVIEWER)).hasStatusOk().bodyJson().isLenientlyEqualTo("""
                {"outcome": "EFFECTIVE", "verdictOnEmptyPopulation": true, "population": {"size": 0}}""");
        assertThat(get(RUNS + "/" + now.id(), REVIEWER)).hasStatusOk().bodyJson().isLenientlyEqualTo("""
                {"outcome": "SOURCE_UNAVAILABLE", "unavailableReason": "NOTHING_TO_TEST",
                 "verdictOnEmptyPopulation": false, "population": {"size": 0}, "beforePeriod": {"populationSize": 1},
                 "unavailableTests": [{"test": "WHOLE_POPULATION", "reason": "NOTHING_TO_TEST"}]}""");
    }

    /** What the other tests found stands beside the test nobody could run. */
    @Test
    void aTestWithoutAnAnswer_isShownBesideTheFindings() {
        ControlRun partial = TestRuns.withoutLogins(TestRuns.SOD, TestRuns.FINISHED_AT, TestRuns.conflict(1));
        given(queries.get(partial.id())).willReturn(partial);

        assertThat(get(RUNS + "/" + partial.id(), REVIEWER)).hasStatusOk().bodyJson().isLenientlyEqualTo("""
                {"outcome": "NOT_EFFECTIVE", "unavailableReason": null, "population": {"size": 1},
                 "findings": [{"code": "CONFLICTING_ROLES"}],
                 "unavailableTests": [{"test": "UNUSED_ACCOUNT", "reason": "OBSERVED_TOO_SHORT"}]}""");
    }

    /** An accepted finding stays among the findings, and the control stays not effective. */
    @Test
    void anAcceptedFinding_namesItsAcceptance() {
        ControlRun run = TestRuns.partlyAccepted(TestRuns.SOD, TestRuns.FINISHED_AT, TestRuns.conflict(1),
                TestRuns.conflict(2));
        given(queries.get(run.id())).willReturn(run);

        assertThat(get(RUNS + "/" + run.id(), REVIEWER)).hasStatusOk().bodyJson().isLenientlyEqualTo("""
                {"outcome": "NOT_EFFECTIVE", "findingCount": 2, "acceptedFindingCount": 1,
                 "findings": [{"subjectId": "id-2", "riskAcceptanceId": null},
                              {"subjectId": "id-1", "riskAcceptanceId": "RA-2026-001"}]}""");
    }

    /** What happened before the audit period has a heading of its own; the outcome and its counts do not know it. */
    @Test
    void whatHappenedBeforeThePeriod_isShownApart() {
        ControlRun run = TestRuns.cleanSinceThePeriod(TestRuns.SOD, TestRuns.FINISHED_AT, TestRuns.conflict(1),
                TestRuns.conflict(2));
        given(queries.get(run.id())).willReturn(run);

        assertThat(get(RUNS + "/" + run.id(), REVIEWER)).hasStatusOk().bodyJson().isLenientlyEqualTo("""
                {"outcome": "EFFECTIVE", "period": {"version": 99, "startsOn": "2026-12-20"},
                 "population": {"size": 1}, "findingCount": 0, "acceptedFindingCount": 0, "findings": [],
                 "beforePeriod": {"populationSize": 2, "findingCount": 2, "acceptedFindingCount": 1,
                   "findings": [{"subjectId": "id-2", "riskAcceptanceId": null},
                                {"subjectId": "id-1", "riskAcceptanceId": "RA-2026-001"}]}}""");
    }

    @Test
    void findingsAreShownWithTheirState() {
        assertThat(get(FINDINGS, REVIEWER)).hasStatusOk().bodyJson().isLenientlyEqualTo("""
                {"findings": [{"controlId": "ITGC-SOD-01", "code": "CONFLICTING_ROLES", "subjectName": "login1",
                  "state": "RISK_ACCEPTED", "beforePeriod": true, "riskAcceptanceId": "RA-2026-001",
                  "firstFoundAt": "2026-12-24T06:00:03Z", "resolvedAt": null}]}""");
    }

    @Test
    void runsOfOneControl_canBeAskedFor() {
        assertThat(get(RUNS + "?control=ITGC-SOD-01&limit=1", REVIEWER)).hasStatusOk();

        then(queries).should().latest(TestRuns.SOD, 1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"?control=sod", "?limit=0", "?limit=101", "/not-a-uuid"})
    void aMalformedRequest_isInvalid(String request) {
        assertThat(get(RUNS + request, REVIEWER)).hasStatus(HttpStatus.BAD_REQUEST)
                .bodyJson().extractingPath("$.errorCode").isEqualTo("INVALID_REQUEST");
    }

    @Test
    void anUnknownRun_isNotFound() {
        UUID unknown = UUID.randomUUID();
        given(queries.get(unknown)).willThrow(new ControlRunNotFoundException(unknown));

        assertThat(get(RUNS + "/" + unknown, REVIEWER)).hasStatus(HttpStatus.NOT_FOUND)
                .bodyJson().extractingPath("$.errorCode").isEqualTo("NOT_FOUND");
    }

    /** The staff the controls look at, customers, and the service's own role. */
    @ParameterizedTest
    @ValueSource(strings = {"USER_ADMIN", "AML_ANALYST", "AML_SUPERVISOR", "TRANSFER_APPROVE", "TRANSFER_CREATE",
        "ITGC_COLLECTOR"})
    void otherRoles_areForbidden(String role) {
        assertThat(get(RUNS, role)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(get(RUNS + "/" + failed.id(), role)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(get(FINDINGS, role)).hasStatus(HttpStatus.FORBIDDEN);
    }

    private MvcTestResult get(String path, String role) {
        return mvc.get().uri(path).header(HttpHeaders.AUTHORIZATION,
                TestTokens.bearer(TestTokens.staff("reader-1", role))).exchange();
    }

    @TestConfiguration(proxyBeanMethods = false)
    @EnableConfigurationProperties(TokenProperties.class)
    @Import({SecurityConfig.class, ProblemDetailSecurityHandler.class, TestTokenConfiguration.class})
    static class Configuration {
    }
}
