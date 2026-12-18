package io.github.egeozdemirr.corebank.aml.domain.alert;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class NameBasedUuidTest {

    @Test
    void theSameName_givesTheSameVersion8Id() {
        UUID id = NameBasedUuid.of("alert\nrule=R01 v1");

        assertThat(NameBasedUuid.of("alert\nrule=R01 v1")).isEqualTo(id);
        assertThat(NameBasedUuid.of("alert\nrule=R01 v2")).isNotEqualTo(id);
        assertThat(id.version()).isEqualTo(8);
        assertThat(id.variant()).isEqualTo(2);
    }
}
