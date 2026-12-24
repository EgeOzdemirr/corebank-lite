package io.github.egeozdemirr.corebank.itgc.application;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.itgc.domain.access.AccountKind;
import io.github.egeozdemirr.corebank.itgc.domain.access.UserAccount;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import io.github.egeozdemirr.corebank.itgc.domain.sod.RoleConflict;
import io.github.egeozdemirr.corebank.itgc.domain.sod.RoleName;
import io.github.egeozdemirr.corebank.itgc.domain.sod.SodMatrix;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SodControlTest {

    @Test
    void namesTheMatrixItJudgesBy_andTestsTheDirectory() {
        SodMatrix matrix = new SodMatrix(7, List.of(new RoleConflict(
                List.of(new RoleName("ITGC_REVIEWER"), new RoleName("USER_ADMIN")), "a reason")), List.of());
        UserAccount both = new UserAccount(new Subject("id", "both"), AccountKind.PERSON, true,
                Set.of("ITGC_REVIEWER", "USER_ADMIN"));

        SodControl control = new SodControl(new SodMatrixInForce(matrix, Instant.EPOCH), () -> List.of(both));

        assertThat(control.definition().id()).hasToString("ITGC-SOD-01");
        assertThat(control.definition().basis()).isEqualTo("sod-matrix v7");
        assertThat(control.examine().findings()).singleElement()
                .satisfies(finding -> assertThat(finding.subject()).isEqualTo(both.subject()));
    }
}
