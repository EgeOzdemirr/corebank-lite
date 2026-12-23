package io.github.egeozdemirr.corebank.aml.infrastructure.evidence;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureOutcome;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureReason;
import io.github.egeozdemirr.corebank.aml.domain.casework.ReportDraft;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriagedAlert;
import io.github.egeozdemirr.corebank.aml.domain.evidence.CaseEvidence;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePack;
import io.github.egeozdemirr.corebank.aml.domain.evidence.PackKeys;
import io.github.egeozdemirr.corebank.aml.domain.evidence.Sha256Digest;
import io.github.egeozdemirr.corebank.aml.support.PackFiles;
import io.github.egeozdemirr.corebank.aml.support.TestCasework;
import io.github.egeozdemirr.corebank.aml.support.TestEvidence;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** What is in a pack (ADR-0034); {@link VerifyEvidencePackScriptTest} checks and opens one. */
class ZipEvidencePackFormatTest {

    private static final String REVISION = "0123456789abcdef0123456789abcdef01234567";
    private static final String MANIFEST = "manifest.json";

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final ZipEvidencePackFormat format = new ZipEvidencePackFormat(jsonMapper, REVISION);
    private final CaseEvidence reported = TestEvidence.of(ClosureOutcome.STR_DRAFTED, ClosureReason.LISTED_PARTY);
    private final EvidencePack pack = format.pack(reported, PackKeys.random());

    @Test
    void theManifest_namesEveryFile_theBuildAndTheCase() {
        Map<String, byte[]> files = PackFiles.of(pack);
        JsonNode manifest = jsonMapper.readTree(files.get(MANIFEST));

        assertThat(files.keySet()).containsExactly("case.csv", "steps.csv", "alerts.csv", "alert-triggers.csv",
                "rule-versions.csv", "report.pdf", "report-draft.pdf", EncryptedFiles.NOTES, EncryptedFiles.PARTIES,
                MANIFEST, "SHA256SUMS");
        assertThat(manifest.get("encryption").values()).extracting(file -> file.get("part").asString() + " "
                + file.get("file").asString()).containsExactly("NOTES notes.json.enc", "PARTIES parties.json.enc");
        assertThat(Sha256Digest.of(files.get(MANIFEST))).isEqualTo(pack.manifestDigest());
        assertThat(manifest.get("caseId").asString()).isEqualTo(reported.closedCase().id().toString());
        assertThat(manifest.get("caseVersion").asInt()).isEqualTo(reported.steps().size());
        assertThat(manifest.get("applicationRevision").asString()).isEqualTo(REVISION);
        assertThat(manifest.get("createdAt").asString()).isEqualTo(reported.approval().at().toString());
        assertThat(manifest.get("files").values()).hasSize(files.size() - 2).allSatisfy(file -> {
            byte[] content = files.get(file.get("path").asString());
            assertThat(file.get("size").asInt()).isEqualTo(content.length);
            assertThat(file.get("sha256").asString()).isEqualTo(Sha256Digest.of(content).hex());
        });
        assertThat(PackFiles.text(files, "SHA256SUMS")).contains(pack.manifestDigest() + "  " + MANIFEST + "\n");
    }

    @Test
    void theTables_holdTheWholeRecord() {
        Map<String, byte[]> files = PackFiles.of(pack);

        assertThat(PackFiles.text(files, "case.csv").lines()).hasSize(2).last().asString()
                .contains("STR_DRAFTED,LISTED_PARTY", TestCasework.SUPERVISOR.value());
        assertThat(PackFiles.text(files, "steps.csv").lines()).hasSize(reported.steps().size() + 1);
        assertThat(PackFiles.text(files, "steps.csv")).contains("REPEATS_COLLECTED,system:aml-case-collection");
        for (TriagedAlert alert : reported.alerts()) {
            assertThat(PackFiles.text(files, "alerts.csv")).contains(alert.id() + ",R05,1,", ",OFAC_SDN,",
                    ",SDN-1001,0.9312");
            assertThat(PackFiles.text(files, "alert-triggers.csv")).contains(
                    alert.id() + ",EVENT," + alert.alert().triggeringEvents().getFirst(),
                    alert.id() + ",TRANSFER," + alert.alert().transfers().getFirst());
        }
        assertThat(PackFiles.text(files, "rule-versions.csv")).contains("\"rule=R05\nversion=1\n",
                reported.rules().getLast().digest().hex());
    }

    @Test
    void theReports_readTheSame_andTheDraftSaysItIsSimulated() throws IOException {
        Map<String, byte[]> files = PackFiles.of(pack);
        String report = pdfText(files.get("report.pdf"));
        String draft = pdfText(files.get("report-draft.pdf"));

        assertThat(report).contains("STR_DRAFTED, LISTED_PARTY", "CLOSED by " + TestCasework.SUPERVISOR.value(),
                "R05", "SDN-1001", reported.alerts().getFirst().alert().transfers().getFirst().toString());
        assertThat(draft).contains(ReportDraft.NOTICE, reported.closedCase().id().toString());
        assertThat(PackFiles.of(format.pack(TestEvidence.of(ClosureOutcome.FALSE_POSITIVE,
                ClosureReason.NOT_THE_LISTED_PARTY), PackKeys.random()))).doesNotContainKey("report-draft.pdf");
    }

    /**
     * Everything but the encrypted files is the same again; their salt is new each time, or equal ones would say so.
     */
    @Test
    void theSameEvidence_givesTheSameFiles_butForTheEncryptedOnes() {
        Map<String, byte[]> files = PackFiles.of(pack);
        Map<String, byte[]> again = PackFiles.of(format.pack(reported, PackKeys.random()));

        assertThat(again.keySet()).isEqualTo(files.keySet());
        assertThat(files.keySet()).filteredOn(name -> !Arrays.equals(files.get(name), again.get(name)))
                .containsExactly(EncryptedFiles.NOTES, EncryptedFiles.PARTIES, MANIFEST, "SHA256SUMS");
    }

    /** The keys open them: VerifyEvidencePackScriptTest. Nothing else in the pack may need erasing one day. */
    @Test
    void notesAndParties_areInTheEncryptedFilesOnly_andReadableNowhere() throws IOException {
        Map<String, byte[]> files = PackFiles.of(pack);
        files.put("report.txt", pdfText(files.get("report.pdf")).getBytes(StandardCharsets.UTF_8));
        files.put("report-draft.txt", pdfText(files.get("report-draft.pdf")).getBytes(StandardCharsets.UTF_8));

        assertThat(files.keySet()).allSatisfy(name -> assertThat(PackFiles.text(files, name)).doesNotContain(
                TestCasework.TEXT, TestCasework.PARTIES.sourceIban().value(),
                TestCasework.PARTIES.targetIban().value(), TestCasework.PARTIES.beneficiaryName().value()));
        assertThat(PackFiles.text(files, "report.txt")).contains(EncryptedFiles.NOTES, EncryptedFiles.PARTIES);
    }

    @Test
    void aLongRecord_goesOnOverSeveralPages() throws IOException {
        PdfReport report = new PdfReport();
        for (int line = 1; line <= 150; line++) {
            report.line("line " + line);
        }
        report.line("word ".repeat(40) + "end").line("x".repeat(250));

        byte[] content = report.as("long.pdf", TestCasework.NOW).content();

        try (PDDocument document = Loader.loadPDF(content)) {
            assertThat(document.getNumberOfPages()).isEqualTo(3);
        }
        assertThat(pdfText(content)).contains("line 1\n", "line 150\n", "end\n");
        assertThat(pdfText(content).chars().filter(character -> character == 'x').count()).isEqualTo(250);
    }

    private static String pdfText(byte[] content) throws IOException {
        try (PDDocument document = Loader.loadPDF(content)) {
            return new PDFTextStripper().getText(document).lines().map(String::strip)
                    .collect(Collectors.joining("\n", "", "\n"));
        }
    }
}
