package io.github.egeozdemirr.corebank.itgc.infrastructure.pack;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.evidence.Sha256;
import io.github.egeozdemirr.corebank.itgc.application.PeriodEvidence;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlRun;
import io.github.egeozdemirr.corebank.itgc.domain.pack.EvidencePack;
import io.github.egeozdemirr.corebank.itgc.support.PackFiles;
import io.github.egeozdemirr.corebank.itgc.support.TestPeriods;
import io.github.egeozdemirr.corebank.itgc.support.TestReviews;
import io.github.egeozdemirr.corebank.itgc.support.TestRuns;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** What is in the pack of an audit period (ADR-0034); {@link VerifyEvidencePackScriptTest} checks and opens one. */
class ZipEvidencePackFormatTest {

    private static final String MANIFEST = "manifest.json";
    private static final String REPORT = "report.pdf";

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final PeriodEvidence evidence = TestPeriods.evidence();
    private final EvidencePack pack = new ZipEvidencePackFormat(jsonMapper, "a-revision")
            .pack(evidence, TestPeriods.KEY);
    private final Map<String, byte[]> files = PackFiles.of(pack);

    @Test
    void theManifest_namesThePeriodAndEveryFile() {
        JsonNode manifest = jsonMapper.readTree(files.get(MANIFEST));

        assertThat(files.keySet()).containsExactly("controls.csv", "runs.csv", "populations.csv", "findings.csv",
                "access-decisions.csv", REPORT, PeopleFile.PATH, MANIFEST, "SHA256SUMS");
        assertThat(manifest.get("packType").asString()).isEqualTo("ITGC_PERIOD");
        assertThat(manifest.get("packId").asString()).isEqualTo(evidence.packId().toString());
        assertThat(manifest.get("auditPeriodVersion").asInt()).isEqualTo(TestRuns.PERIOD.version());
        assertThat(manifest.get("coversFrom").asString()).isEqualTo(TestRuns.PERIOD.startsAt().toString());
        assertThat(manifest.get("createdAt").asString()).isEqualTo(TestPeriods.CREATED_AT.toString());
        assertThat(manifest.get("encryption").values()).singleElement()
                .satisfies(file -> assertThat(file.get("part").asString()).isEqualTo("PEOPLE"));
        assertThat(pack.summary().manifestSha256()).isEqualTo(Sha256.hexOf(files.get(MANIFEST)));
        assertThat(pack.summary().createdBy()).isEqualTo(TestPeriods.CREATED_BY);
    }

    /** The auditor's question: did the control run throughout the period? */
    @Test
    void theTables_sayHowRegularlyEachControlRan_andHowLongAFindingStayedOpen() {
        List<String> controls = PackFiles.text(files, "controls.csv").lines().toList();
        assertThat(controls).hasSize(3);
        assertThat(controls.get(1)).startsWith("ITGC-SOD-01,").contains(",21600,", ",5,2,1,1,3,86400,")
                .endsWith(",NOT_EFFECTIVE,,false");
        assertThat(controls.get(2)).startsWith("ITGC-ZZ-01,").endsWith(",21600" + ",".repeat(14));

        assertThat(PackFiles.text(files, "findings.csv").lines().skip(1)).satisfiesExactly(
                open -> assertThat(open).startsWith("1,ITGC-SOD-01,").contains(",OPEN,").endsWith(",,"),
                resolved -> assertThat(resolved).startsWith("2,ITGC-SOD-01,CONFLICTING_ROLES,RESOLVED,")
                        .endsWith(",21600"));
        assertThat(PackFiles.text(files, "runs.csv").lines()).hasSize(2);
        assertThat(PackFiles.text(files, "populations.csv")).contains("," + TestRuns.SEED + ",");
        assertThat(PackFiles.text(files, "access-decisions.csv").lines()).hasSize(7)
                .anySatisfy(line -> assertThat(line).contains(TestReviews.APPROVER + ",KEEP," + TestReviews.REVIEWER));
    }

    @Test
    void theReport_saysTheSameInWords() throws IOException {
        assertThat(report()).contains("ITGC-SOD-01: Roles are held apart", "3 missed", "PT24H", "PT6H",
                "the control has never run", "1 open, 0 accepted, 1 resolved", "1 of 6 accounts decided",
                TestRuns.PERIOD.rationale());
    }

    /** Nothing to test, no source and an old clean verdict about nothing are three things to an auditor. */
    @Test
    void whatTestedNothing_isMarkedInTheTablesAndTheReport() throws IOException {
        ControlRun old = TestRuns.effectiveOnNothing(TestRuns.SOD, TestRuns.FINISHED_AT);
        ControlRun now = TestRuns.nothingToTest(TestRuns.SOD, TestRuns.FINISHED_AT);
        ControlRun noSource = TestRuns.withoutSource(TestRuns.SOD, TestRuns.FINISHED_AT);
        Map<String, byte[]> packed = PackFiles.of(new ZipEvidencePackFormat(jsonMapper, "a-revision")
                .pack(TestPeriods.evidenceOf(old, now, noSource), TestPeriods.KEY));

        assertThat(PackFiles.text(packed, "runs.csv").lines().skip(1)).satisfiesExactly(
                run -> assertThat(run).contains(",EFFECTIVE,,true,0,"),
                run -> assertThat(run).contains(",SOURCE_UNAVAILABLE,NOTHING_TO_TEST,false,0,"),
                run -> assertThat(run).contains(",SOURCE_UNAVAILABLE,NO_ANSWER,false,0,"));
        assertThat(PackFiles.text(packed, "controls.csv").lines().skip(1)).satisfiesExactly(
                control -> assertThat(control).endsWith(",EFFECTIVE,,true"),
                control -> assertThat(control).endsWith(",SOURCE_UNAVAILABLE,NOTHING_TO_TEST,false"),
                control -> assertThat(control).endsWith(",SOURCE_UNAVAILABLE,NO_ANSWER,false"));
        assertThat(report(packed)).contains("EFFECTIVE (verdict given on an empty population)",
                "SOURCE_UNAVAILABLE (no verdict: the source was read and held nothing to test)",
                "SOURCE_UNAVAILABLE (no verdict: NO_ANSWER)");
    }

    /** A login can be a subject's id or stand in a finding's matter, so no readable file holds either. */
    @Test
    void noReadableFile_saysWhomItIsAbout() throws IOException {
        List<String> secrets = List.of(TestPeriods.LOGIN_IN_ID, TestPeriods.LOGIN_IN_MATTER, "useradmin1",
                TestRuns.conflict(1).subject().id(), TestRuns.conflict(1).subject().name(), "checker1,",
                TestReviews.REASON.text());

        for (Map.Entry<String, byte[]> file : files.entrySet()) {
            String content = REPORT.equals(file.getKey()) ? report() : PackFiles.text(files, file.getKey());
            assertThat(content.replace(TestReviews.APPROVER + ",", "")).as(file.getKey()).doesNotContain(secrets);
        }
        String people = jsonMapper.writeValueAsString(PeopleFile.of(evidence));
        assertThat(people).contains(TestPeriods.LOGIN_IN_ID, TestPeriods.LOGIN_IN_MATTER, TestReviews.REASON.text(),
                "\"login\":\"checker1\"", TestRuns.conflict(1).subject().name());
    }

    @Test
    void theSameEvidence_makesTheSameReadableFiles() {
        Map<String, byte[]> again = PackFiles.of(new ZipEvidencePackFormat(jsonMapper, "a-revision")
                .pack(evidence, TestPeriods.KEY));

        for (String file : List.of("controls.csv", "runs.csv", "populations.csv", "findings.csv",
                "access-decisions.csv", REPORT)) {
            assertThat(again.get(file)).as(file).isEqualTo(files.get(file));
        }
    }

    private String report() throws IOException {
        return report(files);
    }

    private static String report(Map<String, byte[]> pack) throws IOException {
        try (PDDocument document = Loader.loadPDF(pack.get(REPORT))) {
            return new PDFTextStripper().getText(document).replaceAll("\\s+", " ");
        }
    }
}
