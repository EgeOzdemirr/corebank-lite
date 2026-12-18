package io.github.egeozdemirr.corebank.aml.infrastructure.sanctions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.aml.application.LoadSanctionsListService;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.InvalidSanctionsListException;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListVersion;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsSource;
import io.github.egeozdemirr.corebank.aml.support.InMemorySanctionsListStore;
import io.github.egeozdemirr.corebank.aml.support.MutableClock;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.EnumMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

/** Loading the configured lists at start-up (ADR-0031): all three or none, and the digest of the file as read. */
class SanctionsListsConfigTest {

    private static final Map<SanctionsSource, String> SHIPPED = Map.of(
            SanctionsSource.OFAC_SDN, "classpath:sanctions/ofac-sdn.xml",
            SanctionsSource.UN_CONSOLIDATED, "classpath:sanctions/un-consolidated.xml",
            SanctionsSource.EU_FSF, "classpath:sanctions/eu-fsf.xml");

    private final InMemorySanctionsListStore store = new InMemorySanctionsListStore();
    private final LoadSanctionsListService loadService = new LoadSanctionsListService(store,
            new MutableClock(Instant.parse("2026-12-19T01:00:00Z")));

    @Test
    void theShippedListsAreAllInForce_eachWithTheSha256OfItsFile() throws IOException, NoSuchAlgorithmException {
        SanctionsListsInForce inForce = load(SHIPPED);

        assertThat(inForce.versions()).containsOnlyKeys(SanctionsSource.values());
        SanctionsListVersion ofac = inForce.of(SanctionsSource.OFAC_SDN);
        assertThat(ofac.entryCount()).isEqualTo(8);
        assertThat(ofac.loadedBy()).isEqualTo(SanctionsListsConfig.ACTOR);
        try (InputStream file = getClass().getResourceAsStream("/sanctions/ofac-sdn.xml")) {
            assertThat(ofac.digest().hex()).isEqualTo(HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(file.readAllBytes())));
        }
        assertThat(store.versionCount()).isEqualTo(3);
    }

    @Test
    void aListThatCannotBeRead_stopsTheStart() {
        Map<SanctionsSource, String> missing = new EnumMap<>(SHIPPED);
        missing.put(SanctionsSource.EU_FSF, "classpath:sanctions/missing.xml");

        assertThatThrownBy(() -> load(missing)).isInstanceOf(InvalidSanctionsListException.class)
                .hasMessageContaining("EU_FSF: its configured file cannot be read");
    }

    @Test
    void aListInAnotherPublishersFormat_stopsTheStart() {
        Map<SanctionsSource, String> swapped = new EnumMap<>(SHIPPED);
        swapped.put(SanctionsSource.UN_CONSOLIDATED, "classpath:sanctions/eu-fsf.xml");

        assertThatThrownBy(() -> load(swapped)).isInstanceOf(InvalidSanctionsListException.class)
                .hasMessageContaining("UN_CONSOLIDATED: the root element is not CONSOLIDATED_LIST");
    }

    @Test
    void everySourceNeedsALocation() {
        assertThatIllegalArgumentException().isThrownBy(() -> new SanctionsListsProperties(
                Map.of(SanctionsSource.OFAC_SDN, "classpath:sanctions/ofac-sdn.xml"), List.of()))
                .withMessageContaining("no location for");
    }

    private SanctionsListsInForce load(Map<SanctionsSource, String> locations) {
        return new SanctionsListsConfig().sanctionsListsInForce(new SanctionsListsProperties(locations, List.of()),
                new DefaultResourceLoader(), List.of(new OfacSdnSource(), new UnConsolidatedSource(),
                        new EuFsfSource()), loadService);
    }
}
