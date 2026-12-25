package io.github.egeozdemirr.corebank.itgc.infrastructure.sod;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.itgc.domain.sod.RoleName;
import io.github.egeozdemirr.corebank.itgc.domain.sod.SodMatrix;
import io.github.egeozdemirr.corebank.itgc.support.YamlSettings;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The conflicts that were decided (ADR-0033) are the ones in sod-matrix.yml; a pair left out finds nothing. */
class SodMatrixFileTest {

    @Test
    void theFileHoldsTheDecidedConflicts() {
        SodMatrix matrix = matrixInForce();

        assertThat(matrix.conflicts()).map(conflict -> conflict.roles().toString()).containsExactlyInAnyOrder(
                "[TRANSFER_APPROVE, TRANSFER_CREATE]", "[TRANSFER_APPROVE, TRANSFER_REVERSE]",
                "[AML_ANALYST, AML_SUPERVISOR]",
                "[AML_ANALYST, TRANSFER_CREATE]", "[AML_ANALYST, TRANSFER_APPROVE]",
                "[AML_ANALYST, TRANSFER_REVERSE]",
                "[AML_SUPERVISOR, TRANSFER_CREATE]", "[AML_SUPERVISOR, TRANSFER_APPROVE]",
                "[AML_SUPERVISOR, TRANSFER_REVERSE]",
                "[ITGC_REVIEWER, USER_ADMIN]", "[AML_ANALYST, ITGC_REVIEWER]", "[AML_SUPERVISOR, ITGC_REVIEWER]",
                "[INFOSEC_OFFICER, ITGC_REVIEWER]", "[INFOSEC_OFFICER, USER_ADMIN]",
                "[AML_ANALYST, INFOSEC_OFFICER]", "[AML_SUPERVISOR, INFOSEC_OFFICER]");
    }

    @Test
    void noPersonMayHoldAServiceRole() {
        assertThat(matrixInForce().serviceRoles()).map(RoleName::value)
                .isEqualTo(List.of("ACCOUNT_LOOKUP", "ITGC_COLLECTOR", "LEDGER_POSTING", "OB_TPP",
                        "PAYMENT_INITIATION"));
    }

    private static SodMatrix matrixInForce() {
        return YamlSettings.bind("sod-matrix.yml", "corebank.itgc.sod-matrix", SodMatrixProperties.class).toMatrix();
    }
}
