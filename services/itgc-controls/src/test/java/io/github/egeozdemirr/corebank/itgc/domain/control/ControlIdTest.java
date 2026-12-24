package io.github.egeozdemirr.corebank.itgc.domain.control;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ControlIdTest {

    @Test
    void namesItsJobAndItsActor() {
        ControlId control = new ControlId("ITGC-SOD-01");

        assertThat(control.jobName()).isEqualTo("itgc-sod-01");
        assertThat(control.systemActor()).isEqualTo("system:itgc-sod-01");
        assertThat(control).hasToString("ITGC-SOD-01");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "SOD-01", "ITGC-SOD-1", "itgc-sod-01", "ITGC-SOD-01 "})
    void anythingElseIsNoControlId(String value) {
        assertThatThrownBy(() -> new ControlId(value)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aDefinitionNeedsAVersionAndABasis() {
        ControlId control = new ControlId("ITGC-SOD-01");

        assertThatThrownBy(() -> new ControlDefinition(control, 0, "sod-matrix v2"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ControlDefinition(control, 1, " ")).isInstanceOf(IllegalArgumentException.class);
    }
}
