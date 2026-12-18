package io.github.egeozdemirr.corebank.aml.application;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.application.LoadSanctionsListService.LoadedSanctionsList;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListDigest;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListEntryId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListedName;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.PartyType;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsList;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListEntry;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsSource;
import io.github.egeozdemirr.corebank.aml.support.InMemorySanctionsListStore;
import io.github.egeozdemirr.corebank.aml.support.MutableClock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class LoadSanctionsListServiceTest {

    private static final Instant START = Instant.parse("2026-12-19T01:00:00Z");
    private static final String LOADER = "system:sanctions-list-load";

    private final MutableClock clock = new MutableClock(START);
    private final InMemorySanctionsListStore store = new InMemorySanctionsListStore();
    private final LoadSanctionsListService service = new LoadSanctionsListService(store, clock);
    private final SanctionsList list = new SanctionsList(SanctionsSource.UN_CONSOLIDATED,
            Instant.parse("2026-12-14T06:00:00Z"), List.of(new SanctionsListEntry(new ListEntryId("QDi.901"),
                    PartyType.INDIVIDUAL, List.of(new ListedName("MUSTAFA SAHINKAYALI")))));

    @Test
    void aNewFile_isRecordedWithItsEntries_asItsLoader() {
        LoadedSanctionsList loaded = service.load(list, new ListDigest("b".repeat(64)), LOADER);

        assertThat(loaded.added()).isTrue();
        assertThat(loaded.version().loadedBy()).isEqualTo(LOADER);
        assertThat(loaded.version().loadedAt()).isEqualTo(START);
        assertThat(loaded.version().entryCount()).isOne();
        assertThat(store.entriesOf(loaded.version().versionId())).isEqualTo(list.entries());
    }

    /** Another instance, or the next start, loading the same file finds the version recorded the first time. */
    @Test
    void aFileLoadedBefore_isTheVersionRecordedThen() {
        LoadedSanctionsList first = service.load(list, new ListDigest("b".repeat(64)), LOADER);
        clock.advance(Duration.ofDays(1));

        LoadedSanctionsList again = service.load(list, new ListDigest("b".repeat(64)), LOADER);

        assertThat(again.added()).isFalse();
        assertThat(again.version()).isEqualTo(first.version());
        assertThat(store.versionCount()).isOne();
    }

    @Test
    void anotherFile_isAnotherVersion() {
        service.load(list, new ListDigest("b".repeat(64)), LOADER);

        assertThat(service.load(list, new ListDigest("c".repeat(64)), LOADER).added()).isTrue();
        assertThat(store.versionCount()).isEqualTo(2);
    }
}
