package io.github.egeozdemirr.corebank.itgc.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

import io.github.egeozdemirr.corebank.itgc.application.ControlOverview;
import io.github.egeozdemirr.corebank.itgc.application.ControlOverviewService;
import io.github.egeozdemirr.corebank.itgc.application.ControlRunSummary;
import io.github.egeozdemirr.corebank.itgc.application.ControlSummary;
import io.github.egeozdemirr.corebank.itgc.application.RunCounts;
import io.github.egeozdemirr.corebank.itgc.domain.control.Continuity;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlOutcome;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlRun;
import io.github.egeozdemirr.corebank.itgc.domain.control.Pause;
import io.github.egeozdemirr.corebank.itgc.infrastructure.security.SecurityConfig;
import io.github.egeozdemirr.corebank.itgc.support.TestRuns;
import io.github.egeozdemirr.corebank.itgc.support.TestTokenConfiguration;
import io.github.egeozdemirr.corebank.itgc.support.TestTokens;
import io.github.egeozdemirr.corebank.security.ProblemDetailSecurityHandler;
import io.github.egeozdemirr.corebank.security.TokenProperties;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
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

/** The controls and their continuity over HTTP with the production security rules. */
@WebMvcTest(ControlOverviewController.class)
@Import(ControlOverviewApiTest.Configuration.class)
class ControlOverviewApiTest {

    private static final String CONTROLS = "/api/v1/itgc/controls";
    private static final Duration INTERVAL = Duration.ofHours(6);

    @Autowired
    private MockMvcTester mvc;

    @MockitoBean
    private ControlOverviewService controls;

    @ParameterizedTest
    @ValueSource(strings = {"ITGC_REVIEWER", "AUDIT_READ"})
    void theReviewerAndAuditors_seeHowRegularlyEachControlRan(String role) {
        ControlRun run = TestRuns.concluded(TestRuns.SOD, TestRuns.FINISHED_AT);
        Pause pause = new Pause(TestRuns.FINISHED_AT, TestRuns.FINISHED_AT.plus(INTERVAL.multipliedBy(4)));
        given(controls.overview()).willReturn(new ControlOverview(TestRuns.PERIOD, INTERVAL, List.of(
                new ControlOverview.Line(new ControlSummary(run.control(), "Roles are held apart"),
                        Optional.of(new ControlRunSummary(run.id(), run.control(), TestRuns.PERIOD,
                                ControlOutcome.EFFECTIVE, null, new RunCounts(3, 0, 0), RunCounts.NONE,
                                run.startedAt(), run.finishedAt())),
                        Optional.of(new Continuity(run.startedAt(), 5, 2, 1, 1, 3, pause, pause))),
                new ControlOverview.Line(new ControlSummary(run.control(), "Never run"), Optional.empty(),
                        Optional.empty()))));

        assertThat(get(role)).hasStatusOk().bodyJson().isLenientlyEqualTo("""
                {"period": {"version": 99, "startsOn": "2026-12-20"},
                 "controls": [
                   {"controlId": "ITGC-SOD-01", "title": "Roles are held apart", "controlVersion": 1,
                    "basis": "sod-matrix v2", "expectedIntervalSeconds": 21600,
                    "latestRun": {"id": "%s", "outcome": "EFFECTIVE", "populationSize": 3},
                    "continuity": {"observedFrom": "2026-12-24T06:00:00Z", "runs": 5, "runsWithoutVerdict": 2,
                      "runsWithNothingToTest": 1, "verdictsOnEmptyPopulation": 1,
                      "missedRuns": 3,
                      "longestPause": {"from": "2026-12-24T06:00:03Z", "to": "2026-12-25T06:00:03Z", "seconds": 86400},
                      "longestWithoutVerdict": {"seconds": 86400}}},
                   {"title": "Never run", "latestRun": null, "continuity": null}]}""".formatted(run.id()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"INFOSEC_OFFICER", "AML_SUPERVISOR"})
    void anyOtherRole_isForbidden(String role) {
        assertThat(get(role)).hasStatus(HttpStatus.FORBIDDEN);
    }

    @Test
    void withoutAToken_isUnauthorised() {
        assertThat(mvc.get().uri(CONTROLS)).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    private MvcTestResult get(String role) {
        return mvc.get().uri(CONTROLS).header(HttpHeaders.AUTHORIZATION,
                TestTokens.bearer(TestTokens.staff("reader-1", role))).exchange();
    }

    @TestConfiguration(proxyBeanMethods = false)
    @EnableConfigurationProperties(TokenProperties.class)
    @Import({SecurityConfig.class, ProblemDetailSecurityHandler.class, TestTokenConfiguration.class})
    static class Configuration {
    }
}
