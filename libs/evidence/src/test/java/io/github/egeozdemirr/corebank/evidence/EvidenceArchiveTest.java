package io.github.egeozdemirr.corebank.evidence;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** The form every kind of pack has (ADR-0034). */
class EvidenceArchiveTest {

    private static final Instant CREATED_AT = Instant.parse("2026-12-26T08:00:00Z");
    private static final String SECRET = "a reason nobody else may read";
    private static final PackFile TABLE = new CsvTable("id", "text").row(1, "a, \"b\"\nc").as("table.csv");

    private final EvidenceArchive archive = new EvidenceArchive(JsonMapper.builder().build(), "revision-1");

    /** Packs are kept for years, so what their manifests look like does not change by accident. */
    @Test
    void theManifest_hasThisForm() {
        WrittenPack pack = archive.write(description(), List.of(TABLE), List.of());

        String manifest = text(filesOf(pack), "manifest.json");

        assertThat(manifest).isEqualTo("""
                {
                  "formatVersion" : 7,
                  "packType" : "TEST",
                  "zebra" : "first",
                  "apple" : 2,
                  "createdAt" : "2026-12-26T08:00:00Z",
                  "applicationRevision" : "revision-1",
                  "encryption" : [ ],
                  "files" : [ {
                    "path" : "table.csv",
                    "size" : %d,
                    "sha256" : "%s"
                  } ]
                }
                """.formatted(TABLE.size(), TABLE.sha256()));
        assertThat(pack.manifestSha256()).isEqualTo(Sha256.hexOf(manifest.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void anEncryptedFile_isNamedWithItsPartAndCipher_andReadableNowhere() {
        WrittenPack pack = archive.write(description(), List.of(TABLE), List.of(secret()));

        Map<String, byte[]> files = filesOf(pack);

        assertThat(files.keySet()).containsExactly("table.csv", "secret.json.enc", "manifest.json", "SHA256SUMS");
        assertThat(text(files, "manifest.json")).contains("\"part\" : \"SECRET\"", "\"file\" : \"secret.json.enc\"",
                "\"cipher\" : \"aes-256-ctr\"", "\"iterations\" : 600000",
                Sha256.hexOf(files.get("secret.json.enc")));
        assertThat(files.keySet()).allSatisfy(name -> assertThat(text(files, name)).doesNotContain(SECRET));
        assertThat(text(files, "SHA256SUMS")).isEqualTo("%s  table.csv%n%s  secret.json.enc%n%s  manifest.json%n"
                .formatted(TABLE.sha256(), Sha256.hexOf(files.get("secret.json.enc")), pack.manifestSha256())
                .replace(System.lineSeparator(), "\n"));
    }

    @Test
    void theSameFiles_giveTheSamePack() {
        assertThat(archive.write(description(), List.of(TABLE), List.of()).content())
                .isEqualTo(archive.write(description(), List.of(TABLE), List.of()).content());
    }

    @Test
    void aValueWithACommaAQuoteOrALineEnd_isQuoted() {
        assertThat(new String(TABLE.content(), StandardCharsets.UTF_8)).isEqualTo(
                "id,text\r\n1,\"a, \"\"b\"\"\nc\"\r\n");
    }

    @Test
    void aDigest_isWhatSha256sumPrints() {
        assertThat(Sha256.hexOf("abc".getBytes(StandardCharsets.UTF_8)))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    private static PackDescription description() {
        return new PackDescription(7, "TEST", List.of(new PackDescription.Field("zebra", "first"),
                new PackDescription.Field("apple", 2)), CREATED_AT);
    }

    private static EncryptedFile secret() {
        return EncryptedFile.of("SECRET", "secret.json.enc", SECRET.getBytes(StandardCharsets.UTF_8),
                PackKey.random());
    }

    private static String text(Map<String, byte[]> files, String name) {
        return new String(files.get(name), StandardCharsets.UTF_8);
    }

    private static Map<String, byte[]> filesOf(WrittenPack pack) {
        Map<String, byte[]> files = new LinkedHashMap<>();
        try (ZipInputStream content = new ZipInputStream(new ByteArrayInputStream(pack.content()))) {
            for (ZipEntry entry = content.getNextEntry(); entry != null; entry = content.getNextEntry()) {
                files.put(entry.getName(), content.readAllBytes());
            }
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
        return files;
    }
}
