package io.github.egeozdemirr.corebank.aml.domain.staff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** What a note may hold (ADR-0030): enough words, and nobody's IBAN or TCKN. */
class JustificationNoteTest {

    private static final String LONG_ENOUGH = "n".repeat(JustificationNote.MINIMUM_LENGTH);

    @ParameterizedTest
    @ValueSource(strings = {"", "                              ", "not the same", "   padded but short      "})
    void aBlankOrShortNote_isRefused_withoutQuotingIt(String text) {
        assertThatThrownBy(() -> JustificationNote.of(text)).isInstanceOf(InvalidNoteException.class)
                .hasMessage("The note must have 20 to 1000 characters");
    }

    @Test
    void aNote_isStripped_bounded_andHidesItself() {
        JustificationNote note = JustificationNote.of("  " + LONG_ENOUGH + "\n");

        assertThat(note.value()).isEqualTo(LONG_ENOUGH);
        assertThat(note).isEqualTo(JustificationNote.of(LONG_ENOUGH)).hasSameHashCodeAs(
                JustificationNote.of(LONG_ENOUGH)).isNotEqualTo(JustificationNote.of(LONG_ENOUGH + "n"));
        assertThat(note).hasToString("JustificationNote[hidden]");
        assertThatThrownBy(() -> JustificationNote.of("n".repeat(JustificationNote.MAXIMUM_LENGTH + 1)))
                .isInstanceOf(InvalidNoteException.class);
    }

    /** Synthetic numbers: the bank code 99999 belongs to nobody, and the TCKN only satisfies the check digits. */
    @ParameterizedTest
    @ValueSource(strings = {
        "The money came from TR330999990519786457841326 last week.",
        "The money came from TR33 0999 9905 1978 6457 8413 26 last week.",
        "the money came from tr33 0999 9905 1978 6457 8413 26 last week.",
        "The money came from DE89370400440532013000 last week.",
        "The holder is 10000000146, as the branch confirmed."})
    void aNoteWithAnIbanOrATckn_isRefused_withoutQuotingIt(String text) {
        assertThatThrownBy(() -> JustificationNote.of(text)).isInstanceOf(InvalidNoteException.class)
                .hasMessage("The note must not contain an IBAN or a TCKN; the alert already names the transfers");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "Reference 12345678901 of the branch's own ticket system.",
        "Reference 10000000147 has eleven digits and wrong check digits.",
        "Contract 210000000146 is one digit longer than a TCKN.",
        "Invoice TR33 of March, paid in 24 parts over two years."})
    void otherNumbers_areFine(String text) {
        assertThat(JustificationNote.of(text).value()).isEqualTo(text);
    }

    @Test
    void aStoredNote_staysReadable_whateverTheRulesAreToday() {
        assertThat(JustificationNote.stored("short").value()).isEqualTo("short");
    }
}
