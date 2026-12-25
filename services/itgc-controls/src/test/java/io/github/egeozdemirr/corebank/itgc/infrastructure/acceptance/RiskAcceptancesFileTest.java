package io.github.egeozdemirr.corebank.itgc.infrastructure.acceptance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.itgc.domain.change.ChangePolicy;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.support.YamlSettings;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/** risk-acceptances.yml as the service reads it: what the owner approved, and nothing beside it. */
class RiskAcceptancesFileTest {

    private static final Path WORKFLOW = Path.of("../../.github/workflows/ci.yml");

    private final RiskAcceptanceProperties file = YamlSettings.bind("risk-acceptances.yml",
            "corebank.itgc.risk-acceptances", RiskAcceptanceProperties.class);

    /** A further acceptance is a decision of the owner's and has to change this test, too. */
    @Test
    void onlyTheMissingSecondPersonIsAccepted() {
        assertThat(file.toRegister().entries()).singleElement().satisfies(entry -> {
            assertThat(entry.id()).isEqualTo("RA-2026-001");
            assertThat(entry.control()).isEqualTo(new ControlId("ITGC-CM-01"));
            assertThat(entry.findingCode()).isEqualTo(ChangePolicy.NO_INDEPENDENT_APPROVAL);
            assertThat(entry.period().validUntil()).hasToString("2027-06-30");
            assertThat(entry.period().nextReview()).hasToString("2027-03-31");
        });
    }

    @Test
    void theQualityGatesCheckIsAJobOfTheWorkflow() throws IOException {
        assertThat(Files.readString(WORKFLOW)).contains("name: " + file.qualityGateCheck() + "\n");
    }

    @Test
    void anEntryWithoutItsFields_stopsTheStart() {
        RiskAcceptanceProperties incomplete = new RiskAcceptanceProperties(1, "gate",
                List.of(new RiskAcceptanceProperties.Entry("RA-2026-002", "ITGC-CM-01", "SELF_APPROVED", "scope", null,
                        "rationale", null, null, null, null)));

        assertThatThrownBy(incomplete::toRegister).isInstanceOfAny(IllegalArgumentException.class,
                NullPointerException.class);
        assertThat(new RiskAcceptanceProperties(1, "gate", null).toRegister().entries()).isEmpty();
    }
}
