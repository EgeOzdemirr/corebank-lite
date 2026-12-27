package io.github.egeozdemirr.corebank.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.e2e.support.BrowserTestRun;
import io.github.egeozdemirr.corebank.e2e.support.CorebankEnvironment;
import io.github.egeozdemirr.corebank.e2e.support.ItgcClient;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The control reports in a real browser (ADR-0033): a control reviewer goes from the controls to a run and its sample,
 * and to the findings (e2e-tests/browser/tests/itgc-report.spec.ts).
 */
@Tag("controls")
class ItgcReportBrowserE2EIT {

    private static final String REVIEWER = "itgcreviewer1";
    private static final String CONTROL = "ITGC-SOD-01";
    private static final Duration CONTROL_RAN = Duration.ofSeconds(60);

    private final CorebankEnvironment environment = CorebankEnvironment.get();
    private final ItgcClient itgc = new ItgcClient(environment);

    @Test
    void aReviewerReadsAControlsReportInThePanel() {
        await().atMost(CONTROL_RAN).until(() ->
                !itgc.controlRunsAs(REVIEWER, CONTROL).body().path("runs").isEmpty());

        BrowserTestRun run = environment.runBrowserTests("itgc-report", Map.of(
                "REVIEWER_USERNAME", REVIEWER,
                "STAFF_PASSWORD", environment.passwordOf(REVIEWER),
                "CONTROL_ID", CONTROL));

        assertThat(run.passed()).as(run.output()).isTrue();
    }
}
