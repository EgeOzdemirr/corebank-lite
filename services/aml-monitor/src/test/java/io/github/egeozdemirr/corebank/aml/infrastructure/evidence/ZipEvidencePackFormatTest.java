package io.github.egeozdemirr.corebank.aml.infrastructure.evidence;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureOutcome;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureReason;
import io.github.egeozdemirr.corebank.aml.domain.casework.ReportDraft;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriagedAlert;
import io.github.egeozdemirr.corebank.aml.domain.evidence.CaseEvidence;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePack;
import io.github.egeozdemirr.corebank.aml.domain.evidence.Sha256Digest;
import io.github.egeozdemirr.corebank.aml.support.TestCasework;
import io.github.egeozdemirr.corebank.aml.support.TestEvidence;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** What is in a pack, and that scripts/verify-evidence-pack.sh accepts it and nothing else (ADR-0034). */
class ZipEvidencePackFormatTest {

    private static final String REVISION = "0123456789abcdef0123456789abcdef01234567";
    private static final Path SCRIPT = Path.of("..", "..", "scripts", "verify-evidence-pack.sh");
    private static final String MANIFEST = "manifest.json";

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final ZipEvidencePackFormat format = new ZipEvidencePackFormat(jsonMapper, REVISION);
    private final CaseEvidence reported = TestEvidence.of(ClosureOutcome.STR_DRAFTED, ClosureReason.LISTED_PARTY);
    private final EvidencePack pack = format.pack(reported);

    @TempDir
    private Path directory;

    @Test
    void theManifest_namesEveryFile_theBuildAndTheCase() {
        Map<String, byte[]> files = unzip(pack);
        JsonNode manifest = jsonMapper.readTree(files.get(MANIFEST));

        assertThat(files.keySet()).containsExactly("case.csv", "steps.csv", "alerts.csv", "alert-triggers.csv",
                "rule-versions.csv", "report.pdf", "report-draft.pdf", MANIFEST, "SHA256SUMS");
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
        assertThat(text(files, "SHA256SUMS")).contains(pack.manifestDigest() + "  " + MANIFEST + "\n");
    }

    @Test
    void theTables_holdTheWholeRecord() {
        Map<String, byte[]> files = unzip(pack);

        assertThat(text(files, "case.csv").lines()).hasSize(2).last().asString()
                .contains("STR_DRAFTED,LISTED_PARTY", TestCasework.SUPERVISOR.value());
        assertThat(text(files, "steps.csv").lines()).hasSize(reported.steps().size() + 1);
        assertThat(text(files, "steps.csv")).contains("REPEATS_COLLECTED,system:aml-case-collection");
        for (TriagedAlert alert : reported.alerts()) {
            assertThat(text(files, "alerts.csv")).contains(alert.id() + ",R05,1,", ",OFAC_SDN,", ",SDN-1001,0.9312");
            assertThat(text(files, "alert-triggers.csv")).contains(
                    alert.id() + ",EVENT," + alert.alert().triggeringEvents().getFirst(),
                    alert.id() + ",TRANSFER," + alert.alert().transfers().getFirst());
        }
        assertThat(text(files, "rule-versions.csv")).contains("\"rule=R05\nversion=1\n",
                reported.rules().getLast().digest().hex());
    }

    @Test
    void theReports_readTheSame_andTheDraftSaysItIsSimulated() throws IOException {
        Map<String, byte[]> files = unzip(pack);
        String report = pdfText(files.get("report.pdf"));
        String draft = pdfText(files.get("report-draft.pdf"));

        assertThat(report).contains("STR_DRAFTED, LISTED_PARTY", "CLOSED by " + TestCasework.SUPERVISOR.value(),
                "R05", "SDN-1001", reported.alerts().getFirst().alert().transfers().getFirst().toString());
        assertThat(draft).contains(ReportDraft.NOTICE, reported.closedCase().id().toString());
        assertThat(unzip(format.pack(TestEvidence.of(ClosureOutcome.FALSE_POSITIVE,
                ClosureReason.NOT_THE_LISTED_PARTY)))).doesNotContainKey("report-draft.pdf");
    }

    /** The digest is recorded once; whoever makes the pack again from the same record gets the same one. */
    @Test
    void theSameEvidence_givesTheSamePack() {
        EvidencePack again = format.pack(reported);

        assertThat(again.manifestDigest()).isEqualTo(pack.manifestDigest());
        assertThat(again.content()).isEqualTo(pack.content());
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

    @Test
    void theScript_acceptsThePack_withTheRecordedDigestOnly() throws Exception {
        Path file = Files.write(directory.resolve("pack.zip"), pack.content());

        assertThat(verify(file, pack.manifestDigest().hex())).isZero();
        assertThat(verify(file, Sha256Digest.of(new byte[0]).hex())).isEqualTo(1);
        assertThat(verify(file, "not-a-digest")).isEqualTo(1);
    }

    @Test
    void theScript_refusesAChangedFile_anAddedOneAndAMissingOne() throws Exception {
        String digest = pack.manifestDigest().hex();
        Map<String, byte[]> changed = unzip(pack);
        changed.put("case.csv", text(changed, "case.csv").replace("STR_DRAFTED", "FALSE_POSITIVE")
                .getBytes(StandardCharsets.UTF_8));
        Map<String, byte[]> added = unzip(pack);
        added.put("extra.csv", new byte[] {1});
        Map<String, byte[]> missing = unzip(pack);
        missing.remove("report-draft.pdf");
        Map<String, byte[]> elsewhere = unzip(pack);
        elsewhere.put("../outside.csv", new byte[] {1});

        for (Map<String, byte[]> forged : List.of(changed, added, missing, elsewhere)) {
            assertThat(verify(zip(forged), digest)).isEqualTo(1);
        }
        assertThat(directory.getParent().resolve("outside.csv")).doesNotExist();
    }

    private int verify(Path file, String digest) throws IOException, InterruptedException {
        return new ProcessBuilder("bash", SCRIPT.toString(), file.toString(), digest)
                .redirectErrorStream(true).redirectOutput(directory.resolve("output.txt").toFile()).start().waitFor();
    }

    private Path zip(Map<String, byte[]> files) throws IOException {
        Path file = directory.resolve("forged.zip");
        try (ZipOutputStream archive = new ZipOutputStream(Files.newOutputStream(file))) {
            for (Map.Entry<String, byte[]> entry : files.entrySet()) {
                archive.putNextEntry(new ZipEntry(entry.getKey()));
                archive.write(entry.getValue());
                archive.closeEntry();
            }
        }
        return file;
    }

    private static Map<String, byte[]> unzip(EvidencePack pack) {
        Map<String, byte[]> files = new LinkedHashMap<>();
        try (ZipInputStream archive = new ZipInputStream(new ByteArrayInputStream(pack.content()))) {
            for (ZipEntry entry = archive.getNextEntry(); entry != null; entry = archive.getNextEntry()) {
                files.put(entry.getName(), archive.readAllBytes());
            }
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
        return files;
    }

    private static String text(Map<String, byte[]> files, String name) {
        return new String(files.get(name), StandardCharsets.UTF_8);
    }

    private static String pdfText(byte[] content) throws IOException {
        try (PDDocument document = Loader.loadPDF(content)) {
            return new PDFTextStripper().getText(document).lines().map(String::strip)
                    .collect(Collectors.joining("\n", "", "\n"));
        }
    }
}
