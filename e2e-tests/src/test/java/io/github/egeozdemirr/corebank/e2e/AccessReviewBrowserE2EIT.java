package io.github.egeozdemirr.corebank.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.e2e.support.BrowserTestRun;
import io.github.egeozdemirr.corebank.e2e.support.CorebankEnvironment;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * An access review in a real browser (ADR-0033): a control reviewer opens it and decides on a colleague, but is offered
 * neither their own account nor another reviewer's, which information security decides on
 * (e2e-tests/browser/tests/access-review.spec.ts).
 */
@Tag("controls")
class AccessReviewBrowserE2EIT {

    private static final String REVIEWER = "itgcreviewer1";
    private static final String OFFICER = "infosecofficer1";

    private final CorebankEnvironment environment = CorebankEnvironment.get();

    @Test
    void aReviewerAndInformationSecurityDecideInThePanel() {
        BrowserTestRun run = environment.runBrowserTests("access-review", Map.of(
                "REVIEWER_USERNAME", REVIEWER,
                "REVIEWER_PASSWORD", environment.passwordOf(REVIEWER),
                "OFFICER_USERNAME", OFFICER,
                "OFFICER_PASSWORD", environment.passwordOf(OFFICER),
                "OTHER_REVIEWER", "itgcreviewer2",
                "COLLEAGUE", "accountadmin1"));

        assertThat(run.passed()).as(run.output()).isTrue();
    }
}
