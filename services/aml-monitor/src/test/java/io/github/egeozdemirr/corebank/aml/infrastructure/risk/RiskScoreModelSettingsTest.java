package io.github.egeozdemirr.corebank.aml.infrastructure.risk;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.domain.risk.RiskScoreModel;
import io.github.egeozdemirr.corebank.aml.support.YamlSettings;
import java.time.Duration;
import org.junit.jupiter.api.Test;

/**
 * Pins the risk score model in aml-rules.yml (K20): a registered version keeps its half-life, so a changed half-life
 * must come with a new version, and this test changes with it in the same pull request.
 */
class RiskScoreModelSettingsTest {

    @Test
    void version3HalvesAnAlertsWeightEvery90Days() {
        RiskScoreModel model = YamlSettings.bind("aml-rules.yml", "corebank.aml.risk-score.model",
                RiskScoreProperties.Model.class).toModel();

        assertThat(model).isEqualTo(new RiskScoreModel(3, Duration.ofDays(90)));
    }
}
