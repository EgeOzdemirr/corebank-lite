package io.github.egeozdemirr.corebank.aml.infrastructure.sanctions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.InvalidSanctionsListException;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListedName;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.PartyType;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsList;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListEntry;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The three readers against the synthetic lists the service ships, and against files they must refuse. */
class SanctionsListSourcesTest {

    private final OfacSdnSource ofac = new OfacSdnSource();
    private final UnConsolidatedSource un = new UnConsolidatedSource();
    private final EuFsfSource eu = new EuFsfSource();

    @Test
    void ofac_readsIndividualsAndEntities_withStrongAliases_andLeavesOutVesselsAircraftAndWeakAliases()
            throws IOException {
        SanctionsList list = shipped(ofac, "ofac-sdn.xml");

        assertThat(list.publishedAt()).isEqualTo(Instant.parse("2026-12-15T00:00:00Z"));
        assertThat(list.entries()).hasSize(8).extracting(entry -> entry.entryId().value())
                .doesNotContain("90006", "90010");
        assertThat(names(entry(list, "90001"))).containsExactly("Kerem Ali YAPTIRIMOĞLU", "Kerem YAPTIRIMOGLU");
        assertThat(entry(list, "90003").partyType()).isEqualTo(PartyType.ENTITY);
        assertThat(names(entry(list, "90003"))).containsExactly("ÖRNEK DENİZ TAŞIMACILIK A.Ş.",
                "ORNEK DENIZ TASIMACILIK");
    }

    @Test
    void un_readsTheFourNameParts_andGoodAliases_andLeavesOutLowOnes() throws IOException {
        SanctionsList list = shipped(un, "un-consolidated.xml");

        assertThat(list.publishedAt()).isEqualTo(Instant.parse("2026-12-14T06:00:00Z"));
        assertThat(list.entries()).hasSize(5);
        assertThat(names(entry(list, "QDi.901"))).containsExactly("MUSTAFA SAHINKAYALI", "MOUSTAFA SHAHINKAYALI");
        assertThat(names(entry(list, "QDi.903"))).containsExactly("HALIL IBRAHIM OZTOPRAKLI");
        assertThat(entry(list, "QDe.901").partyType()).isEqualTo(PartyType.ENTITY);
    }

    @Test
    void eu_readsWholeNamesOrTheirParts_strongAliasesOnly_withTheFilesOffset() throws IOException {
        SanctionsList list = shipped(eu, "eu-fsf.xml");

        assertThat(list.publishedAt()).isEqualTo(Instant.parse("2026-12-15T08:30:00Z"));
        assertThat(list.entries()).hasSize(5);
        assertThat(names(entry(list, "900001"))).containsExactly("Cemile Yıldırımkayalı", "Djemile Yildirimkayali");
        assertThat(entry(list, "900001").partyType()).isEqualTo(PartyType.INDIVIDUAL);
        assertThat(entry(list, "900003").partyType()).isEqualTo(PartyType.ENTITY);
    }

    @Test
    void ofac_refusesARecordCountThatIsNotTheFilesEntries() {
        String file = """
                <sdnList><publshInformation><Publish_Date>12/15/2026</Publish_Date><Record_Count>2</Record_Count>
                </publshInformation><sdnEntry><uid>1</uid><lastName>A</lastName><sdnType>Entity</sdnType></sdnEntry>
                </sdnList>""";

        assertThatThrownBy(() -> ofac.read(xml(file))).isInstanceOf(InvalidSanctionsListException.class)
                .hasMessageContaining("Record_Count is 2 but the file has 1 entries");
    }

    /** A DOCTYPE could expand entities or fetch files (XXE): none is accepted, whatever it declares. */
    @Test
    void everyReader_refusesADoctype() {
        String file = """
                <?xml version="1.0"?>
                <!DOCTYPE export [<!ENTITY secret SYSTEM "file:///etc/passwd">]>
                <export generationDate="2026-12-15T09:30:00.000+01:00"><sanctionEntity logicalId="1">
                <subjectType code="person"/><nameAlias wholeName="&secret;" strong="true"/></sanctionEntity>
                </export>""";

        for (SanctionsListSource reader : List.<SanctionsListSource>of(ofac, un, eu)) {
            assertThatThrownBy(() -> reader.read(xml(file))).isInstanceOf(InvalidSanctionsListException.class)
                    .hasMessageContaining("without a DOCTYPE");
        }
    }

    @Test
    void aReader_refusesAnotherPublishersFile_aBrokenDate_orAnEntryWithoutAName() {
        String unnamed = """
                <export generationDate="2026-12-15T09:30:00.000+01:00"><sanctionEntity logicalId="1">
                <subjectType code="person"/><nameAlias wholeName="Weak Only" strong="false"/></sanctionEntity>
                </export>""";
        String undated = "<CONSOLIDATED_LIST dateGenerated=\"15/12/2026\"><INDIVIDUALS/></CONSOLIDATED_LIST>";

        assertThatThrownBy(() -> un.read(xml(unnamed))).isInstanceOf(InvalidSanctionsListException.class)
                .hasMessageContaining("root element is not CONSOLIDATED_LIST");
        assertThatThrownBy(() -> eu.read(xml(unnamed))).isInstanceOf(InvalidSanctionsListException.class)
                .hasMessageContaining("Entry 1 has no name");
        assertThatThrownBy(() -> un.read(xml(undated))).isInstanceOf(InvalidSanctionsListException.class)
                .hasMessageContaining("dateGenerated");
        assertThatThrownBy(() -> ofac.read(xml("<sdnList>"))).isInstanceOf(InvalidSanctionsListException.class);
    }

    @Test
    void eu_namesAnAliasWithoutAWholeNameByItsParts() {
        String file = """
                <export xmlns="http://eu.europa.ec/fpi/fsd/export" generationDate="2026-12-15T09:30:00.000Z">
                <sanctionEntity logicalId="5"><subjectType code="person"/>
                <nameAlias firstName="Oğuzhan" middleName="" lastName="Erdemtepe" wholeName=""/></sanctionEntity>
                </export>""";

        assertThat(names(eu.read(xml(file)).entries().getFirst())).containsExactly("Oğuzhan Erdemtepe");
    }

    private static SanctionsList shipped(SanctionsListSource reader, String file) throws IOException {
        try (InputStream xml = SanctionsListSourcesTest.class.getResourceAsStream("/sanctions/" + file)) {
            return reader.read(xml);
        }
    }

    private static SanctionsListEntry entry(SanctionsList list, String entryId) {
        return list.entries().stream().filter(entry -> entry.entryId().value().equals(entryId)).findFirst()
                .orElseThrow();
    }

    private static List<String> names(SanctionsListEntry entry) {
        return entry.names().stream().map(ListedName::value).toList();
    }

    private static InputStream xml(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }
}
