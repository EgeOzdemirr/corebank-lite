package io.github.egeozdemirr.corebank.itgc.infrastructure.pack;

import io.github.egeozdemirr.corebank.evidence.EncryptedFile;
import io.github.egeozdemirr.corebank.evidence.EvidenceArchive;
import io.github.egeozdemirr.corebank.evidence.PackDescription;
import io.github.egeozdemirr.corebank.evidence.PackFile;
import io.github.egeozdemirr.corebank.evidence.PackKey;
import io.github.egeozdemirr.corebank.evidence.WrittenPack;
import io.github.egeozdemirr.corebank.itgc.application.EvidencePackFormat;
import io.github.egeozdemirr.corebank.itgc.application.PeriodEvidence;
import io.github.egeozdemirr.corebank.itgc.domain.control.AuditPeriod;
import io.github.egeozdemirr.corebank.itgc.domain.pack.EvidenceKey;
import io.github.egeozdemirr.corebank.itgc.domain.pack.EvidencePack;
import io.github.egeozdemirr.corebank.itgc.domain.pack.PackSummary;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.json.JsonMapper;

/**
 * What the pack of an audit period holds (ADR-0034): tables, a report, and one encrypted file with everything that says
 * whom or what a finding, a sample or a review is about ({@link PeopleFile}).
 */
final class ZipEvidencePackFormat implements EvidencePackFormat {

    private static final int FORMAT_VERSION = 1;
    private static final String PACK_TYPE = "ITGC_PERIOD";

    private final EvidenceArchive archive;
    private final JsonMapper jsonMapper;

    ZipEvidencePackFormat(JsonMapper jsonMapper, String applicationRevision) {
        this.archive = new EvidenceArchive(jsonMapper, applicationRevision);
        this.jsonMapper = jsonMapper;
    }

    @Override
    public EvidencePack pack(PeriodEvidence evidence, EvidenceKey key) {
        List<PackFile> readable = new ArrayList<>(PeriodTables.of(evidence));
        readable.add(PeriodReport.of(evidence));
        EncryptedFile people = EncryptedFile.of(PeopleFile.PART, PeopleFile.PATH, jsonMapper
                .writerWithDefaultPrettyPrinter().writeValueAsBytes(PeopleFile.of(evidence)), new PackKey(key.hex()));
        WrittenPack written = archive.write(description(evidence), readable, List.of(people));
        AuditPeriod period = evidence.overview().period();
        return new EvidencePack(new PackSummary(evidence.packId(), period.version(), period.startsAt(),
                evidence.createdBy(), evidence.createdAt(), written.manifestSha256()), written.content());
    }

    private static PackDescription description(PeriodEvidence evidence) {
        AuditPeriod period = evidence.overview().period();
        return new PackDescription(FORMAT_VERSION, PACK_TYPE, List.of(
                new PackDescription.Field("packId", evidence.packId()),
                new PackDescription.Field("auditPeriodVersion", period.version()),
                new PackDescription.Field("coversFrom", period.startsAt())), evidence.createdAt());
    }
}
