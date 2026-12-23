package io.github.egeozdemirr.corebank.aml.infrastructure.evidence;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidenceKey;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The encryption of a pack's notes and parties, checked against the real openssl (ADR-0034). */
class OpenSslEncryptionTest {

    private static final String TEXT = "{\"action\":\"CLOSURE_PROPOSED\",\"note\":\"Amount 1000 explained\"}";
    private static final byte[] PLAINTEXT = TEXT.getBytes(StandardCharsets.UTF_8);
    private static final String ITERATIONS = "600000";
    private static final int HEADER_BYTES = 16;
    private static final int MAGIC_BYTES = 8;

    private final EvidenceKey key = EvidenceKey.random();

    @TempDir
    private Path directory;

    /**
     * The parameters ADR-0034 names, and no other: above all not the MD5 or single-round derivation of old OpenSSLs.
     */
    @Test
    void theKeyIsDerivedWithPbkdf2AndSha256_notWithOpenSslsOldDerivation() throws Exception {
        byte[] file = OpenSslEncryption.encrypt(PLAINTEXT, key);

        assertThat(opened(file, "-pbkdf2", "-md", "sha256", "-iter", ITERATIONS)).isEqualTo(TEXT);

        List<List<String>> others = List.of(List.of("-md", "sha256"), List.of("-md", "md5"),
                List.of("-pbkdf2", "-md", "sha1", "-iter", ITERATIONS),
                List.of("-pbkdf2", "-md", "sha256", "-iter", "10000"));
        for (List<String> derivation : others) {
            assertThat(opened(file, derivation.toArray(String[]::new))).as("%s", derivation).isNotEqualTo(TEXT);
        }
    }

    @Test
    void everyFile_hasARandomSaltOf8Bytes_soNoKeystreamIsUsedTwice() {
        byte[] first = OpenSslEncryption.encrypt(PLAINTEXT, key);
        byte[] second = OpenSslEncryption.encrypt(PLAINTEXT, key);

        assertThat(first).hasSize(HEADER_BYTES + PLAINTEXT.length);
        assertThat(new String(first, 0, MAGIC_BYTES, StandardCharsets.US_ASCII)).isEqualTo("Salted__");
        assertThat(Arrays.copyOfRange(first, MAGIC_BYTES, HEADER_BYTES))
                .isNotEqualTo(Arrays.copyOfRange(second, MAGIC_BYTES, HEADER_BYTES));
        assertThat(Arrays.copyOfRange(first, HEADER_BYTES, first.length))
                .isNotEqualTo(Arrays.copyOfRange(second, HEADER_BYTES, second.length));
    }

    /**
     * Why the manifest's digest and its record in the audit trail are needed: whoever changes the file chooses what it
     * says, without the key, and openssl opens it without a word. VerifyEvidencePackScriptTest shows who notices.
     */
    @Test
    void theEncryptionAlone_doesNotNoticeAChange() throws Exception {
        byte[] file = OpenSslEncryption.encrypt(PLAINTEXT, key);
        file[HEADER_BYTES + TEXT.indexOf("1000")] ^= '1' ^ '9';

        assertThat(opened(file, "-pbkdf2", "-md", "sha256", "-iter", ITERATIONS))
                .isEqualTo(TEXT.replace("1000", "9000"));
    }

    /** What openssl makes of the file: the text, or noise. */
    private String opened(byte[] file, String... derivation) throws IOException, InterruptedException {
        Path encrypted = Files.write(directory.resolve("file.enc"), file);
        Path output = directory.resolve("file.txt");
        ProcessBuilder openssl = new ProcessBuilder(Stream.concat(Stream.of("openssl", "enc", "-d", "-aes-256-ctr",
                "-in", encrypted.toString(), "-pass", "env:PACK_PASS"), Stream.of(derivation)).toList())
                .redirectOutput(output.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD);
        openssl.environment().put("PACK_PASS", key.hex());
        assertThat(openssl.start().waitFor()).as("openssl reports no error, whatever comes out").isZero();
        return new String(Files.readAllBytes(output), StandardCharsets.UTF_8);
    }
}
