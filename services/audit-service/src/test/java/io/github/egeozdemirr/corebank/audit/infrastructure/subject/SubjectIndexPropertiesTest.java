package io.github.egeozdemirr.corebank.audit.infrastructure.subject;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class SubjectIndexPropertiesTest {

    @Test
    void settingsThatCannotWork_stopTheService() {
        assertThatThrownBy(() -> new SubjectIndexProperties(0, 0)).hasMessageContaining("page-size");
        assertThatThrownBy(() -> new SubjectIndexProperties(1, -1)).hasMessageContaining("rebuild");
    }
}
