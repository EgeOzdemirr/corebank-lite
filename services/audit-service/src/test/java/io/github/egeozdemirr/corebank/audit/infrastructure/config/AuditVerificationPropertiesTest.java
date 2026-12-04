package io.github.egeozdemirr.corebank.audit.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;

class AuditVerificationPropertiesTest {

    /** A page of zero records would end the walk at once and report an unread chain as valid. */
    @Test
    void pageSize_mustBePositive() {
        assertThatIllegalArgumentException().isThrownBy(() -> new AuditVerificationProperties(0))
                .withMessageContaining("page-size");
        assertThat(new AuditVerificationProperties(1).pageSize()).isEqualTo(1);
    }
}
