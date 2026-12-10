package io.github.egeozdemirr.corebank.audit.domain.viewing;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PersonalDataMaskTest {

    private static final String IBAN = "TR330009999900000000001234";

    @Test
    void iban_keepsOnlyItsLastFourDigits_underAnyField() {
        assertThat(PersonalDataMask.mask("sourceIban", IBAN)).isEqualTo("TR** **** **** **** **** ** 1234");
        assertThat(PersonalDataMask.mask("note", IBAN)).isEqualTo("TR** **** **** **** **** ** 1234");
        assertThat(PersonalDataMask.mask(null, IBAN)).doesNotContain("0009999900000000");
    }

    @Test
    void valueUnderAnIbanField_thatIsNoIban_isHiddenCompletely() {
        assertThat(PersonalDataMask.mask("targetIban", "TR990999990000PII0000000001")).isEqualTo("****");
        assertThat(PersonalDataMask.mask("IBAN", "")).isEqualTo("****");
    }

    @Test
    void name_keepsTheFirstLetterOfEachPart() {
        assertThat(PersonalDataMask.mask("beneficiaryName", "Mehmet Demir")).isEqualTo("M*** D***");
        assertThat(PersonalDataMask.mask("holderName", "  Şule   Çağla Ömür ")).isEqualTo("Ş*** Ç*** Ö***");
        assertThat(PersonalDataMask.mask("holderName", "")).isEmpty();
    }

    @Test
    void otherValues_areShownAsStored() {
        assertThat(PersonalDataMask.mask("eventType", "TransferRequested")).isEqualTo("TransferRequested");
        assertThat(PersonalDataMask.mask("reasonCode", "FRAUD_SUSPECTED")).isEqualTo("FRAUD_SUSPECTED");
        assertThat(PersonalDataMask.mask("makerUserId", "maker-1")).isEqualTo("maker-1");
        // The service that relayed an open banking payment stays visible to the auditor (ADR-0026).
        assertThat(PersonalDataMask.mask("initiatingClientId", "open-banking-service"))
                .isEqualTo("open-banking-service");
        assertThat(PersonalDataMask.mask(null, "plain")).isEqualTo("plain");
    }
}
