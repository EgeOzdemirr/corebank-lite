package io.github.egeozdemirr.corebank.evidence;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.SequencedMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import tools.jackson.databind.ObjectWriter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes a pack: a ZIP with its files and the manifest that names each of them with its size and digest (ADR-0034).
 * {@code SHA256SUMS} covers the manifest too, for {@code sha256sum -c}; it proves only that the files fit together.
 * That nobody replaced them all is what the manifest's digest in the audit trail proves.
 */
public final class EvidenceArchive {

    private static final String MANIFEST = "manifest.json";
    private static final String SUMS = "SHA256SUMS";

    private final ObjectWriter manifestWriter;
    private final String applicationRevision;

    /** @param applicationRevision the commit the running build was made from, which the manifest names */
    public EvidenceArchive(JsonMapper jsonMapper, String applicationRevision) {
        this.manifestWriter = jsonMapper.writerWithDefaultPrettyPrinter();
        this.applicationRevision = applicationRevision;
    }

    public WrittenPack write(PackDescription description, List<PackFile> readable, List<EncryptedFile> encrypted) {
        List<PackFile> files = Stream.concat(readable.stream(), encrypted.stream().map(EncryptedFile::file))
                .collect(Collectors.toCollection(ArrayList::new));
        PackFile manifest = PackFile.text(MANIFEST,
                manifestWriter.writeValueAsString(manifest(description, files, encrypted)) + "\n");
        files.add(manifest);
        files.add(PackFile.text(SUMS, files.stream().map(file -> file.sha256() + "  " + file.path() + "\n")
                .collect(Collectors.joining())));
        return new WrittenPack(zip(files, description.createdAt()), manifest.sha256());
    }

    /** What the pack is about, which build made it, how its encrypted files are opened, and its files. */
    private SequencedMap<String, Object> manifest(PackDescription description, List<PackFile> files,
                                                  List<EncryptedFile> encrypted) {
        SequencedMap<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("formatVersion", description.formatVersion());
        manifest.put("packType", description.packType());
        description.subject().forEach(field -> manifest.put(field.name(), field.value()));
        manifest.put("createdAt", description.createdAt());
        manifest.put("applicationRevision", applicationRevision);
        manifest.put("encryption", encrypted.stream().map(Encryption::of).toList());
        manifest.put("files", files.stream().map(ListedFile::of).toList());
        return manifest;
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

    /** An encrypted file and what openssl enc needs to open it with the key of its part. */
    record Encryption(String part, String file, String cipher, int iterations) {

        static Encryption of(EncryptedFile encrypted) {
            return new Encryption(encrypted.part(), encrypted.file().path(), OpenSslEncryption.CIPHER,
                    OpenSslEncryption.ITERATIONS);
        }
    }

    /** A file of the pack as the manifest names it. */
    record ListedFile(String path, int size, String sha256) {

        static ListedFile of(PackFile file) {
            return new ListedFile(file.path(), file.size(), file.sha256());
        }
    }
}
