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
import io.github.egeozdemirr.corebank.aml.domain.evidence.PackKeys;
import io.github.egeozdemirr.corebank.aml.support.PackFiles;
import io.github.egeozdemirr.corebank.aml.support.TestCasework;
import io.github.egeozdemirr.corebank.aml.support.TestEvidence;
import io.github.egeozdemirr.corebank.aml.support.TestPackKeys;
import io.github.egeozdemirr.corebank.aml.support.VerificationScript.Result;
import io.github.egeozdemirr.corebank.aml.support.VerificationScript;
import io.github.egeozdemirr.corebank.evidence.Sha256;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * scripts/verify-evidence-pack.sh accepts a pack as it was made and nothing else, opens its notes and its parties, each
 * while its key is kept, and proves the pack unchanged just the same once a key is gone (ADR-0034).
 */
class VerifyEvidencePackScriptTest {

    private static final int OK = 200;
    private static final int CONFLICT = 409;
    private static final String NOT_KEPT = "{\"errorCode\":\"EVIDENCE_KEY_NOT_KEPT\"}";

    private static final String MANIFEST = "manifest.json";
    private static final String SUMS = "SHA256SUMS";
    private static final String NOTES = "notes";
    private static final String PARTIES = "parties";
    private static final String NOTES_KEY = "/evidence-notes-key-reveals";
    private static final String PARTIES_KEY = "/evidence-parties-key-reveals";

    private static final String[] PARTIES_IN_FULL = {TestCasework.PARTIES.sourceIban().value(),
        TestCasework.PARTIES.targetIban().value(), TestCasework.PARTIES.beneficiaryName().value()};
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final int USAGE = 2;

    private final PackKeys keys = TestPackKeys.random();
    private final EvidencePack pack = new ZipEvidencePackFormat(JSON, "unknown").pack(
            TestEvidence.of(ClosureOutcome.STR_DRAFTED, ClosureReason.LISTED_PARTY), keys);
    private final String digest = pack.manifestDigest().hex();

    @TempDir
    private Path directory;
    private VerificationScript script;
    private String file;
    private HttpServer gateway;
    private final List<String> requests = new CopyOnWriteArrayList<>();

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
        assertThat(script.run(Map.of(), file, Sha256.hexOf(new byte[0])).exitCode()).isEqualTo(MISMATCH);
        assertThat(script.run(Map.of(), file, "not-a-digest").exitCode()).isEqualTo(MISMATCH);
    }

    @Test
    void aChangedFile_anAddedOneAndAMissingOne_areRefused() {
        Map<String, byte[]> changed = PackFiles.of(pack);
        changed.put("case.csv", PackFiles.text(changed, "case.csv").replace("STR_DRAFTED", "FALSE_POSITIVE")
                .getBytes(StandardCharsets.UTF_8));
        Map<String, byte[]> changedNotes = PackFiles.of(pack);
        changedNotes.get(EncryptedFiles.NOTES)[changedNotes.get(EncryptedFiles.NOTES).length - 1] ^= 1;
        Map<String, byte[]> added = PackFiles.of(pack);
        added.put("extra.csv", new byte[] {1});
        Map<String, byte[]> missing = PackFiles.of(pack);
        missing.remove("report-draft.pdf");
        Map<String, byte[]> elsewhere = PackFiles.of(pack);
        elsewhere.put("../outside.csv", new byte[] {1});

        for (Map<String, byte[]> forged : List.of(changed, changedNotes, added, missing, elsewhere)) {
            String forgery = script.save(PackFiles.zip(forged)).toString();
            assertThat(script.run(Map.of(KEY, keys.notes().hex()), OPEN, NOTES, forgery, digest)).satisfies(result -> {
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
        String original = Sha256.hexOf(forged.get(EncryptedFiles.NOTES));
        forged.get(EncryptedFiles.NOTES)[forged.get(EncryptedFiles.NOTES).length - 1] ^= 1;
        Map<String, String> environment = gateway(Map.of(NOTES_KEY, given(keys.notes())));

        Result oldManifest = script.run(environment, OPEN, NOTES, script.save(PackFiles.zip(forged)).toString());
        assertThat(oldManifest.exitCode()).isEqualTo(MISMATCH);
        assertThat(oldManifest.output()).contains(EncryptedFiles.NOTES).doesNotContain(TestCasework.TEXT);

        String changed = Sha256.hexOf(forged.get(EncryptedFiles.NOTES));
        replace(forged, MANIFEST, original, changed);
        String forgedDigest = Sha256.hexOf(forged.get(MANIFEST));
        replace(forged, SUMS, original, changed);
        replace(forged, SUMS, digest, forgedDigest);
        String forgery = script.save(PackFiles.zip(forged)).toString();

        assertThat(script.run(Map.of(), forgery, forgedDigest).exitCode())
                .as("the forged pack agrees with itself").isEqualTo(VERIFIED);
        Result newManifest = script.run(environment, OPEN, NOTES, forgery);
        assertThat(newManifest.exitCode()).as("but not with the audit trail").isEqualTo(MISMATCH);
        assertThat(newManifest.output()).contains("not the one the audit trail recorded")
                .doesNotContain(TestCasework.TEXT);
    }

    @Test
    void eachKey_opensItsOwnPart_andNothingOfTheOther() {
        Result notes = script.run(Map.of(KEY, keys.notes().hex()), OPEN, NOTES, file, digest);
        Result parties = script.run(Map.of(KEY, keys.parties().hex()), OPEN, PARTIES, file, digest);

        assertThat(notes.exitCode()).as(notes.output()).isEqualTo(VERIFIED);
        assertThat(notes.output()).contains("complete and unchanged", "\"action\": \"CLOSURE_PROPOSED\"",
                TestCasework.TEXT).doesNotContain(keys.notes().hex()).doesNotContain(PARTIES_IN_FULL);
        assertThat(parties.exitCode()).as(parties.output()).isEqualTo(VERIFIED);
        assertThat(parties.output()).contains(PARTIES_IN_FULL).contains("\"state\": \"UNAVAILABLE\"")
                .doesNotContain(TestCasework.TEXT, keys.parties().hex());

        assertThat(script.run(Map.of(KEY, keys.notes().hex()), OPEN, PARTIES, file, digest)).satisfies(refused -> {
            assertThat(refused.exitCode()).as("an auditor's key").isEqualTo(MISMATCH);
            assertThat(refused.output()).doesNotContain(PARTIES_IN_FULL);
        });
        assertThat(script.run(Map.of(KEY, keys.parties().hex()), OPEN, NOTES, file, digest).exitCode())
                .isEqualTo(MISMATCH);
    }

    @Test
    void aKeyThatIsNone_opensNothing_andNothingIsPrintedWithoutBeingAsked() {
        assertThat(script.run(Map.of(KEY, "short"), OPEN, NOTES, file, digest).exitCode()).isEqualTo(MISMATCH);
        assertThat(script.run(Map.of(KEY, keys.notes().hex()), file, digest).output())
                .doesNotContain(TestCasework.TEXT);
        assertThat(script.run(Map.of(KEY, keys.notes().hex()), OPEN, file, digest).exitCode())
                .as("which part has to be said").isEqualTo(USAGE);
    }

    /** The auditor asks for the notes with nobody of the AML staff involved: the fake gateway knows no other user. */
    @Test
    void theNotesKey_isAskedForAsTheAuditor_andThePartiesKeyAsASupervisor() throws IOException {
        Map<String, String> environment = gateway(Map.of(NOTES_KEY, given(keys.notes()),
                PARTIES_KEY, given(keys.parties())));

        Result notes = script.run(environment, OPEN, NOTES, file);
        assertThat(notes.exitCode()).as(notes.output()).isEqualTo(VERIFIED);
        assertThat(notes.output()).contains("is the one recorded: " + digest, TestCasework.TEXT);
        assertThat(requests).anySatisfy(request -> assertThat(request).contains(NOTES_KEY, "AUDIT_SAMPLING"))
                .noneSatisfy(request -> assertThat(request).contains("amlsupervisor1"));

        requests.clear();
        Result parties = script.run(environment, OPEN, PARTIES, file);
        assertThat(parties.exitCode()).as(parties.output()).isEqualTo(VERIFIED);
        assertThat(parties.output()).contains(PARTIES_IN_FULL);
        assertThat(requests).anySatisfy(request -> assertThat(request).contains("amlsupervisor1"))
                .anySatisfy(request -> assertThat(request).contains(PARTIES_KEY, "DECISION_REVIEW"));
    }

    /** A false positive's pack after 90 days: still proved unchanged, its reason readable, its parties gone. */
    @Test
    void onceThePartiesKeyIsDestroyed_thePackIsStillProved_andItsNotesStillOpen() throws IOException {
        Map<String, String> environment = gateway(Map.of(NOTES_KEY, given(keys.notes()), PARTIES_KEY, NOT_KEPT));

        Result verified = script.run(environment, file);
        Result notes = script.run(environment, OPEN, NOTES, file);
        Result parties = script.run(environment, OPEN, PARTIES, file);

        assertThat(verified.exitCode()).as(verified.output()).isEqualTo(VERIFIED);
        assertThat(notes.exitCode()).as(notes.output()).isEqualTo(VERIFIED);
        assertThat(notes.output()).contains(TestCasework.TEXT);
        assertThat(parties.exitCode()).as(parties.output()).isEqualTo(VERIFIED_BUT_NOT_OPENED);
        assertThat(parties.output()).contains("complete and unchanged", "The parties cannot be read any more")
                .doesNotContain(PARTIES_IN_FULL);
    }

    @Test
    void aGatewayThatFails_isNotTakenForADestroyedKey() throws IOException {
        Map<String, String> environment = gateway(Map.of(NOTES_KEY, "{\"errorCode\":\"SOMETHING_ELSE\"}"));

        Result failed = script.run(environment, OPEN, NOTES, file);

        assertThat(failed.exitCode()).isEqualTo(MISMATCH);
        assertThat(failed.output()).contains("SOMETHING_ELSE").doesNotContain("cannot be read any more");
    }

    /** Packs made while both parts were in one file (format 2) open as the parties, whose key they kept. */
    @Test
    void aPackWithBothPartsInOneFile_opensAsTheParties() {
        Map<String, byte[]> files = PackFiles.of(pack);
        JsonNode manifest = JSON.readTree(files.get(MANIFEST));
        ObjectNode older = manifest.deepCopy().asObject();
        older.set("encryption", older.get("encryption").get(1).deepCopy().asObject().without("part"));
        files.put(MANIFEST, JSON.writeValueAsBytes(older));
        String olderPack = script.save(PackFiles.zip(files)).toString();
        String olderDigest = Sha256.hexOf(files.get(MANIFEST));
        Map<String, String> key = Map.of(KEY, keys.parties().hex());

        assertThat(script.run(key, OPEN, PARTIES, olderPack, olderDigest)).satisfies(opened -> {
            assertThat(opened.exitCode()).as(opened.output()).isEqualTo(VERIFIED);
            assertThat(opened.output()).contains(PARTIES_IN_FULL);
        });
        assertThat(script.run(key, OPEN, NOTES, olderPack, olderDigest).exitCode())
                .isEqualTo(VERIFIED_BUT_NOT_OPENED);
    }

    private static void replace(Map<String, byte[]> files, String name, String old, String replacement) {
        String text = PackFiles.text(files, name);
        assertThat(text).contains(old);
        files.put(name, text.replace(old, replacement).getBytes(StandardCharsets.UTF_8));
    }

    private static String given(EvidenceKey key) {
        return "{\"key\":\"" + key.hex() + "\"}";
    }

    /** Keycloak, the audit trail with this pack's digest, and aml-monitor, which refuses what is no key. */
    private Map<String, String> gateway(Map<String, String> keyAnswers) throws IOException {
        gateway = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        answer("/realms/corebank/protocol/openid-connect/token", OK, "{\"access_token\":\"token\"}");
        answer("/audit/verify", OK, "{\"status\":\"VALID\"}");
        answer("/audit/records", OK, "{\"totalRecords\":1,\"records\":[{\"message\":{\"payload\":{\"caseId\":\""
                + pack.caseId() + "\",\"manifestSha256\":\"" + digest + "\"}}}]}");
        keyAnswers.forEach((path, body) -> answer("/api/v1/aml/cases/" + pack.caseId() + path,
                body.contains("\"key\"") ? OK : CONFLICT, body));
        gateway.start();
        String url = "http://" + gateway.getAddress().getAddress().getHostAddress() + ":"
                + gateway.getAddress().getPort();
        return Map.of("GATEWAY_URL", url, "KEYCLOAK_URL", url, "COREBANK_DEMO_USER_PASSWORD", "synthetic",
                "COREBANK_AML_USER_PASSWORD", "synthetic");
    }

    private void answer(String path, int status, String body) {
        gateway.createContext(path, exchange -> {
            requests.add(exchange.getRequestURI() + " "
                    + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            send(exchange, status, body.getBytes(StandardCharsets.UTF_8));
        });
    }

    private static void send(HttpExchange exchange, int status, byte[] body) throws IOException {
        try (exchange) {
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
        }
    }
}
