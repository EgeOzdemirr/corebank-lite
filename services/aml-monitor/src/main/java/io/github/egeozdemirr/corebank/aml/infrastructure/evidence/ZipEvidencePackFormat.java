package io.github.egeozdemirr.corebank.aml.infrastructure.evidence;

import io.github.egeozdemirr.corebank.aml.application.EvidencePackFormat;
import io.github.egeozdemirr.corebank.aml.domain.evidence.CaseEvidence;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePack;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePart;
import io.github.egeozdemirr.corebank.aml.domain.evidence.PackKeys;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import tools.jackson.databind.json.JsonMapper;

/**
 * A ZIP with the case's tables, its report and the manifest that names each of them with its size and digest
 * (ADR-0034). {@code SHA256SUMS} covers the manifest too, for {@code sha256sum -c}; it proves only that the files
 * fit together. That nobody replaced them all is what the manifest's digest in the audit trail proves.
 * Notes and parties are in {@link EncryptedFiles} only; everything else is ids, codes and amounts.
 */
final class ZipEvidencePackFormat implements EvidencePackFormat {

    private static final int FORMAT_VERSION = 3;
    private static final String MANIFEST = "manifest.json";
    private static final String SUMS = "SHA256SUMS";

    private final JsonMapper jsonMapper;
    private final EncryptedFiles encryptedFiles;
    private final String applicationRevision;

    ZipEvidencePackFormat(JsonMapper jsonMapper, String applicationRevision) {
        this.jsonMapper = jsonMapper;
        this.encryptedFiles = new EncryptedFiles(jsonMapper);
        this.applicationRevision = applicationRevision;
    }

    @Override
    public EvidencePack pack(CaseEvidence evidence, PackKeys keys) {
        List<PackFile> files = new ArrayList<>(EvidenceTables.of(evidence));
        files.add(EvidenceReports.caseReport(evidence));
        if (evidence.hasReportDraft()) {
            files.add(EvidenceReports.reportDraft(evidence));
        }
        files.addAll(encryptedFiles.of(evidence, keys));
        PackFile manifest = PackFile.text(MANIFEST, jsonMapper.writerWithDefaultPrettyPrinter()
                .writeValueAsString(manifest(evidence, files)) + "\n");
        files.add(manifest);
        files.add(PackFile.text(SUMS, files.stream().map(file -> file.digest() + "  " + file.path() + "\n")
                .collect(Collectors.joining())));
        return new EvidencePack(evidence.closedCase().id(), evidence.closedCase().version(),
                evidence.closedCase().account(), evidence.approval(), manifest.digest(),
                zip(files, evidence.approval().at()));
    }

    private Manifest manifest(CaseEvidence evidence, List<PackFile> files) {
        return new Manifest(FORMAT_VERSION, "AML_CASE", evidence.closedCase().id().value(),
                evidence.closedCase().version(), evidence.approval().at(), applicationRevision,
                Stream.of(EvidencePart.values()).map(Encryption::of).toList(),
                files.stream().map(file -> new ListedFile(file.path(), file.size(), file.digest().hex())).toList());
    }

    private static byte[] zip(List<PackFile> files, Instant modifiedAt) {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (ZipOutputStream archive = new ZipOutputStream(output)) {
            for (PackFile file : files) {
                archive.putNextEntry(entryOf(file, modifiedAt));
                archive.write(file.content());
                archive.closeEntry();
            }
        } catch (IOException unwritable) {
            throw new UncheckedIOException("the evidence pack was not written", unwritable);
        }
        return output.toByteArray();
    }

    private static ZipEntry entryOf(PackFile file, Instant modifiedAt) {
        ZipEntry entry = new ZipEntry(file.path());
        entry.setTimeLocal(modifiedAt.atOffset(ZoneOffset.UTC).toLocalDateTime());
        return entry;
    }

    /** What the pack is about, which build made it, how its encrypted files are opened, and its files. */
    record Manifest(int formatVersion, String packType, UUID caseId, int caseVersion, Instant createdAt,
                    String applicationRevision, List<Encryption> encryption, List<ListedFile> files) {

        Manifest {
            encryption = List.copyOf(encryption);
            files = List.copyOf(files);
        }
    }

    /** An encrypted file and what openssl enc needs to open it with the key of its part. */
    record Encryption(EvidencePart part, String file, String cipher, int iterations) {

        static Encryption of(EvidencePart part) {
            return new Encryption(part, EncryptedFiles.nameOf(part), OpenSslEncryption.CIPHER,
                    OpenSslEncryption.ITERATIONS);
        }
    }

    /** A file of the pack as the manifest names it. */
    record ListedFile(String path, int size, String sha256) {
    }
}
