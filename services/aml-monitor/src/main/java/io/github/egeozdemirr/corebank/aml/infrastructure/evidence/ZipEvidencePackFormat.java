package io.github.egeozdemirr.corebank.aml.infrastructure.evidence;

import io.github.egeozdemirr.corebank.aml.application.EvidencePackFormat;
import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.evidence.CaseEvidence;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePack;
import io.github.egeozdemirr.corebank.aml.domain.evidence.PackKeys;
import io.github.egeozdemirr.corebank.aml.domain.evidence.Sha256Digest;
import io.github.egeozdemirr.corebank.evidence.EvidenceArchive;
import io.github.egeozdemirr.corebank.evidence.PackDescription;
import io.github.egeozdemirr.corebank.evidence.PackFile;
import io.github.egeozdemirr.corebank.evidence.WrittenPack;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.json.JsonMapper;

/**
 * What the pack of a closed case holds (ADR-0034): the case's tables, its report and, if one was proposed, the report
 * draft. Notes and parties are in {@link EncryptedFiles} only; everything else is ids, codes and amounts.
 */
final class ZipEvidencePackFormat implements EvidencePackFormat {

    private static final int FORMAT_VERSION = 3;
    private static final String PACK_TYPE = "AML_CASE";

    private final EvidenceArchive archive;
    private final EncryptedFiles encryptedFiles;

    ZipEvidencePackFormat(JsonMapper jsonMapper, String applicationRevision) {
        this.archive = new EvidenceArchive(jsonMapper, applicationRevision);
        this.encryptedFiles = new EncryptedFiles(jsonMapper);
    }

    @Override
    public EvidencePack pack(CaseEvidence evidence, PackKeys keys) {
        List<PackFile> readable = new ArrayList<>(EvidenceTables.of(evidence));
        readable.add(EvidenceReports.caseReport(evidence));
        if (evidence.hasReportDraft()) {
            readable.add(EvidenceReports.reportDraft(evidence));
        }
        AmlCase closed = evidence.closedCase();
        WrittenPack written = archive.write(description(closed, evidence.approval().at()), readable,
                encryptedFiles.of(evidence, keys));
        return new EvidencePack(closed.id(), closed.version(), closed.account(), evidence.approval(),
                new Sha256Digest(written.manifestSha256()), written.content());
    }

    private static PackDescription description(AmlCase closed, Instant closedAt) {
        return new PackDescription(FORMAT_VERSION, PACK_TYPE, List.of(
                new PackDescription.Field("caseId", closed.id().value()),
                new PackDescription.Field("caseVersion", closed.version())), closedAt);
    }
}
