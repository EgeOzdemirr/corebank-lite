package io.github.egeozdemirr.corebank.aml.domain.sanctions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class SanctionsListTest {

    private static final Instant PUBLISHED = Instant.parse("2026-12-15T00:00:00Z");
    private static final String DIGEST = "a".repeat(64);

    @Test
    void anEntryKeepsItsNamesInOrder_withoutRepeats_primaryFirst() {
        SanctionsListEntry entry = entry("90001", "Kerem  Ali YAPTIRIMOĞLU ", "Kerem YAPTIRIMOGLU",
                "Kerem Ali YAPTIRIMOĞLU");

        assertThat(entry.names()).extracting(ListedName::value)
                .containsExactly("Kerem Ali YAPTIRIMOĞLU", "Kerem YAPTIRIMOGLU");
        assertThat(entry.primaryName().value()).isEqualTo("Kerem Ali YAPTIRIMOĞLU");
    }

    @Test
    void anEntryWithoutAName_orAnEmptyList_orAnEntryListedTwice_isRefused() {
        assertThatThrownBy(() -> new SanctionsListEntry(new ListEntryId("1"), PartyType.ENTITY, List.of()))
                .isInstanceOf(InvalidSanctionsListException.class).hasMessageContaining("no name");
        assertThatThrownBy(() -> new SanctionsList(SanctionsSource.UN_CONSOLIDATED, PUBLISHED, List.of()))
                .isInstanceOf(InvalidSanctionsListException.class).hasMessageContaining("no entry");
        assertThatThrownBy(() -> new SanctionsList(SanctionsSource.EU_FSF, PUBLISHED,
                List.of(entry("7", "A"), entry("7", "B"))))
                .isInstanceOf(InvalidSanctionsListException.class).hasMessageContaining("entry 7 twice");
    }

    @Test
    void namesAndIdsMustHaveAUsableForm() {
        assertThatThrownBy(() -> new ListedName("   ")).isInstanceOf(InvalidSanctionsListException.class);
        assertThatThrownBy(() -> new ListedName("x".repeat(401))).isInstanceOf(InvalidSanctionsListException.class);
        assertThatThrownBy(() -> new ListEntryId("QDi 901")).isInstanceOf(InvalidSanctionsListException.class);
        assertThat(new ListEntryId("QDi.901").value()).isEqualTo("QDi.901");
        assertThatIllegalArgumentException().isThrownBy(() -> new ListDigest("A".repeat(64)));
    }

    @Test
    void theSameFileOfASource_isTheSameVersion_onEveryLoad() {
        SanctionsList list = new SanctionsList(SanctionsSource.OFAC_SDN, PUBLISHED, List.of(entry("90001", "A")));
        SanctionsListVersion first = SanctionsListVersion.of(list, new ListDigest(DIGEST), "system:test", PUBLISHED);
        SanctionsListVersion later = SanctionsListVersion.of(list, new ListDigest(DIGEST), "someone", Instant.now());

        assertThat(later.versionId()).isEqualTo(first.versionId());
        assertThat(first.entryCount()).isOne();
        assertThat(SanctionsListVersionId.of(SanctionsSource.EU_FSF, new ListDigest(DIGEST)))
                .isNotEqualTo(first.versionId());
        assertThat(ListDigest.of(new byte[32]).hex()).isEqualTo("0".repeat(64));
    }

    private static SanctionsListEntry entry(String id, String... names) {
        return new SanctionsListEntry(new ListEntryId(id), PartyType.INDIVIDUAL,
                List.of(names).stream().map(ListedName::new).toList());
    }
}
