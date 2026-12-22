package io.github.egeozdemirr.corebank.aml.domain.sanctions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** A whitelist decision holds while the list says the same about the entry (ADR-0031). */
class ListEntryDigestTest {

    private static final ListEntryId ID = new ListEntryId("90001");

    @Test
    void theSameTypeAndNames_giveTheSameDigest_whateverTheVersion() {
        assertThat(digest(PartyType.INDIVIDUAL, "Kerem Ali", "K. Ali"))
                .isEqualTo(digest(PartyType.INDIVIDUAL, "Kerem Ali", "K. Ali"));
    }

    @Test
    void anotherTypeNameOrAlias_givesAnotherDigest() {
        assertThat(List.of(digest(PartyType.INDIVIDUAL, "Kerem Ali", "K. Ali"),
                digest(PartyType.ENTITY, "Kerem Ali", "K. Ali"), digest(PartyType.INDIVIDUAL, "Kerem Ali"),
                digest(PartyType.INDIVIDUAL, "Kerem Ali", "K. Alı"),
                digest(PartyType.INDIVIDUAL, "Kerem Ali\n6:K. Ali"))).doesNotHaveDuplicates();
    }

    @Test
    void aDigest_is64HexDigits() {
        assertThatIllegalArgumentException().isThrownBy(() -> new ListEntryDigest("ABC"));
    }

    private static ListEntryDigest digest(PartyType type, String... names) {
        return ListEntryDigest.of(new SanctionsListEntry(ID, type, Stream.of(names).map(ListedName::new).toList()));
    }
}
