package io.github.egeozdemirr.corebank.aml.infrastructure.evidence;

import static io.github.egeozdemirr.corebank.aml.support.VerificationScript.KEY;
import static io.github.egeozdemirr.corebank.aml.support.VerificationScript.MISMATCH;
import static io.github.egeozdemirr.corebank.aml.support.VerificationScript.OPEN;
import static io.github.egeozdemirr.corebank.aml.support.VerificationScript.VERIFIED;
import static io.github.egeozdemirr.corebank.aml.support.VerificationScript.VERIFIED_BUT_NOT_OPENED;
import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureOutcome;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureReason;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidenceKey;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePack;
import io.github.egeozdemirr.corebank.aml.domain.evidence.Sha256Digest;
import io.github.egeozdemirr.corebank.aml.support.PackFiles;
import io.github.egeozdemirr.corebank.aml.support.TestCasework;
import io.github.egeozdemirr.corebank.aml.support.TestEvidence;
import io.github.egeozdemirr.corebank.aml.support.VerificationScript;
import io.github.egeozdemirr.corebank.aml.support.VerificationScript.Result;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

/**
 * scripts/verify-evidence-pack.sh accepts a pack as it was made and nothing else, opens its notes and parties while
 * their key is kept, and proves the pack unchanged just the same once the key is gone (ADR-0034).
 */
class VerifyEvidencePackScriptTest {

    private static final int OK = 200;
    private static final int CONFLICT = 409;
    private static final String NOT_KEPT = "{\"errorCode\":\"EVIDENCE_KEY_NOT_KEPT\"}";

    private static final String MANIFEST = "manifest.json";
    private static final String SUMS = "SHA256SUMS";

    private final EvidenceKey key = EvidenceKey.random();
    private final EvidencePack pack = new ZipEvidencePackFormat(JsonMapper.builder().build(), "unknown").pack(
            TestEvidence.of(ClosureOutcome.STR_DRAFTED, ClosureReason.LISTED_PARTY), key);
    private final String digest = pack.manifestDigest().hex();

    @TempDir
    private Path directory;
    private VerificationScript script;
    private String file;
    private HttpServer gateway;

    @BeforeEach
    void savePack() {
        script = new VerificationScript(directory);
        file = script.save(pack.content()).toString();
    }

    @AfterEach
    void stopGateway() {
        if (gateway != null) {
            gateway.stop(0);
        }
    }

    @Test
    void thePack_isAccepted_withTheRecordedDigestOnly() {
        assertThat(script.run(Map.of(), file, digest).exitCode()).isEqualTo(VERIFIED);
        assertThat(script.run(Map.of(), file, Sha256Digest.of(new byte[0]).hex()).exitCode()).isEqualTo(MISMATCH);
        assertThat(script.run(Map.of(), file, "not-a-digest").exitCode()).isEqualTo(MISMATCH);
    }

    @Test
    void aChangedFile_anAddedOneAndAMissingOne_areRefused() {
        Map<String, byte[]> changed = PackFiles.of(pack);
        changed.put("case.csv", PackFiles.text(changed, "case.csv").replace("STR_DRAFTED", "FALSE_POSITIVE")
                .getBytes(StandardCharsets.UTF_8));
        Map<String, byte[]> changedNotes = PackFiles.of(pack);
        changedNotes.get(PersonalDataFile.NAME)[changedNotes.get(PersonalDataFile.NAME).length - 1] ^= 1;
        Map<String, byte[]> added = PackFiles.of(pack);
        added.put("extra.csv", new byte[] {1});
        Map<String, byte[]> missing = PackFiles.of(pack);
        missing.remove("report-draft.pdf");
        Map<String, byte[]> elsewhere = PackFiles.of(pack);
        elsewhere.put("../outside.csv", new byte[] {1});

        for (Map<String, byte[]> forged : List.of(changed, changedNotes, added, missing, elsewhere)) {
            String forgery = script.save(PackFiles.zip(forged)).toString();
            assertThat(script.run(Map.of(KEY, key.hex()), OPEN, forgery, digest)).satisfies(result -> {
                assertThat(result.exitCode()).isEqualTo(MISMATCH);
                assertThat(result.output()).doesNotContain(TestCasework.TEXT);
            });
        }
        assertThat(directory.getParent().resolve("outside.csv")).doesNotExist();
    }

    /**
     * The encryption does not notice a change (OpenSslEncryptionTest), so these two do: the manifest's digest of the
     * encrypted file and, for a forger who makes a new manifest too, the manifest's own digest in the audit trail.
     */
    @Test
    void aChangedEncryptedPart_isCaughtByTheManifest_andWithANewManifestByTheAuditTrail() throws IOException {
        Map<String, byte[]> forged = PackFiles.of(pack);
        String original = Sha256Digest.of(forged.get(PersonalDataFile.NAME)).hex();
        forged.get(PersonalDataFile.NAME)[forged.get(PersonalDataFile.NAME).length - 1] ^= 1;
        Map<String, String> environment = gateway(OK, "{\"key\":\"" + key.hex() + "\"}");

        Result oldManifest = script.run(environment, OPEN, script.save(PackFiles.zip(forged)).toString());
        assertThat(oldManifest.exitCode()).isEqualTo(MISMATCH);
        assertThat(oldManifest.output()).contains(PersonalDataFile.NAME).doesNotContain(TestCasework.TEXT);

        String changed = Sha256Digest.of(forged.get(PersonalDataFile.NAME)).hex();
        replace(forged, MANIFEST, original, changed);
        String forgedDigest = Sha256Digest.of(forged.get(MANIFEST)).hex();
        replace(forged, SUMS, original, changed);
        replace(forged, SUMS, digest, forgedDigest);
        String forgery = script.save(PackFiles.zip(forged)).toString();

        assertThat(script.run(Map.of(), forgery, forgedDigest).exitCode())
                .as("the forged pack agrees with itself").isEqualTo(VERIFIED);
        Result newManifest = script.run(environment, OPEN, forgery);
        assertThat(newManifest.exitCode()).as("but not with the audit trail").isEqualTo(MISMATCH);
        assertThat(newManifest.output()).contains("not the one the audit trail recorded")
                .doesNotContain(TestCasework.TEXT);
    }

    @Test
    void theKey_opensTheNotesAndTheParties() {
        Result opened = script.run(Map.of(KEY, key.hex()), OPEN, file, digest);

        assertThat(opened.exitCode()).as(opened.output()).isEqualTo(VERIFIED);
        assertThat(opened.output()).contains("complete and unchanged", "\"action\": \"CLOSURE_PROPOSED\"",
                TestCasework.TEXT, TestCasework.PARTIES.sourceIban().value(),
                TestCasework.PARTIES.targetIban().value(), TestCasework.PARTIES.beneficiaryName().value(),
                "\"state\": \"UNAVAILABLE\"").doesNotContain(key.hex());
    }

    @Test
    void anotherKey_opensNothing_andNothingIsPrintedWithoutBeingAsked() {
        assertThat(script.run(Map.of(KEY, EvidenceKey.random().hex()), OPEN, file, digest).exitCode())
                .isEqualTo(MISMATCH);
        assertThat(script.run(Map.of(KEY, "short"), OPEN, file, digest).exitCode()).isEqualTo(MISMATCH);
        assertThat(script.run(Map.of(KEY, key.hex()), file, digest).output()).doesNotContain(TestCasework.TEXT);
    }

    @Test
    void theDigestAndTheKey_comeFromTheGateway_whileTheKeyIsKept() throws IOException {
        Map<String, String> environment = gateway(OK, "{\"key\":\"" + key.hex() + "\"}");

        Result opened = script.run(environment, OPEN, file);

        assertThat(opened.exitCode()).as(opened.output()).isEqualTo(VERIFIED);
        assertThat(opened.output()).contains("is the one recorded: " + digest, TestCasework.TEXT);
    }

    /** What is left of a pack after its retention period: proof that it is the one made then, and no personal data. */
    @Test
    void onceTheKeyIsDestroyed_thePackIsStillProvedUnchanged_andCannotBeOpened() throws IOException {
        Map<String, String> environment = gateway(CONFLICT, NOT_KEPT);

        Result verified = script.run(environment, file);
        Result notOpened = script.run(environment, OPEN, file);

        assertThat(verified.exitCode()).as(verified.output()).isEqualTo(VERIFIED);
        assertThat(notOpened.exitCode()).as(notOpened.output()).isEqualTo(VERIFIED_BUT_NOT_OPENED);
        assertThat(notOpened.output()).contains("complete and unchanged", "cannot be read any more")
                .doesNotContain(TestCasework.TEXT);
    }

    @Test
    void aGatewayThatFails_isNotTakenForADestroyedKey() throws IOException {
        Result failed = script.run(gateway(CONFLICT, "{\"errorCode\":\"SOMETHING_ELSE\"}"), OPEN, file);

        assertThat(failed.exitCode()).isEqualTo(MISMATCH);
        assertThat(failed.output()).contains("SOMETHING_ELSE").doesNotContain("cannot be read any more");
    }

    private static void replace(Map<String, byte[]> files, String name, String old, String replacement) {
        String text = PackFiles.text(files, name);
        assertThat(text).contains(old);
        files.put(name, text.replace(old, replacement).getBytes(StandardCharsets.UTF_8));
    }

    /** Keycloak, the audit trail with this pack's digest, and aml-monitor answering for the key. */
    private Map<String, String> gateway(int keyStatus, String keyAnswer) throws IOException {
        gateway = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        answer("/realms/corebank/protocol/openid-connect/token", OK, "{\"access_token\":\"token\"}");
        answer("/audit/verify", OK, "{\"status\":\"VALID\"}");
        answer("/audit/records", OK, "{\"totalRecords\":1,\"records\":[{\"message\":{\"payload\":{\"caseId\":\""
                + pack.caseId() + "\",\"manifestSha256\":\"" + digest + "\"}}}]}");
        answer("/api/v1/aml/cases/" + pack.caseId() + "/evidence-key-reveals", keyStatus, keyAnswer);
        gateway.start();
        String url = "http://" + gateway.getAddress().getAddress().getHostAddress() + ":"
                + gateway.getAddress().getPort();
        return Map.of("GATEWAY_URL", url, "KEYCLOAK_URL", url, "COREBANK_DEMO_USER_PASSWORD", "synthetic",
                "COREBANK_AML_USER_PASSWORD", "synthetic");
    }

    private void answer(String path, int status, String body) {
        gateway.createContext(path, exchange -> send(exchange, status, body.getBytes(StandardCharsets.UTF_8)));
    }

    private static void send(HttpExchange exchange, int status, byte[] body) throws IOException {
        try (exchange) {
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
        }
    }
}
