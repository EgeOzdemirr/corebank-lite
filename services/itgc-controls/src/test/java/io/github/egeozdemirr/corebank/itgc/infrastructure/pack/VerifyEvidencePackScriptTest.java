package io.github.egeozdemirr.corebank.itgc.infrastructure.pack;

import static io.github.egeozdemirr.corebank.itgc.support.VerificationScript.KEY;
import static io.github.egeozdemirr.corebank.itgc.support.VerificationScript.MISMATCH;
import static io.github.egeozdemirr.corebank.itgc.support.VerificationScript.OPEN;
import static io.github.egeozdemirr.corebank.itgc.support.VerificationScript.VERIFIED;
import static io.github.egeozdemirr.corebank.itgc.support.VerificationScript.VERIFIED_BUT_NOT_OPENED;
import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import io.github.egeozdemirr.corebank.itgc.domain.pack.EvidencePack;
import io.github.egeozdemirr.corebank.itgc.support.PackFiles;
import io.github.egeozdemirr.corebank.itgc.support.TestPeriods;
import io.github.egeozdemirr.corebank.itgc.support.TestReviews;
import io.github.egeozdemirr.corebank.itgc.support.VerificationScript;
import io.github.egeozdemirr.corebank.itgc.support.VerificationScript.Result;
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
import tools.jackson.databind.json.JsonMapper;

/**
 * The script that checks an AML case's pack checks a period's pack by the same rules (ADR-0034): as it was made and
 * nothing else, opened for the auditor while its key is kept, and proved just the same once the key is gone.
 */
class VerifyEvidencePackScriptTest {

    private static final String PEOPLE = "people";
    private static final int OK = 200;
    private static final int CONFLICT = 409;
    private static final int LIST_END = 250;
    private static final String FIRST_PAGE = "{\"records\":[],\"totalRecords\":101,\"upTo\":" + LIST_END + "}";
    private static final String NOT_KEPT = "{\"errorCode\":\"EVIDENCE_KEY_NOT_KEPT\"}";

    private final EvidencePack pack = new ZipEvidencePackFormat(JsonMapper.builder().build(), "unknown")
            .pack(TestPeriods.evidence(), TestPeriods.KEY);
    private final String digest = pack.summary().manifestSha256();
    private final List<String> requests = new CopyOnWriteArrayList<>();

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
    void thePack_isAcceptedAsItWasMade_andOpensWithItsKey() {
        Result opened = script.run(Map.of(KEY, TestPeriods.KEY.hex()), OPEN, PEOPLE, file, digest);

        assertThat(opened.exitCode()).as(opened.output()).isEqualTo(VERIFIED);
        assertThat(opened.output()).contains("complete and unchanged", TestPeriods.LOGIN_IN_ID,
                TestReviews.REASON.text()).doesNotContain(TestPeriods.KEY.hex());
        assertThat(script.run(Map.of(), file, "0".repeat(64)).exitCode()).isEqualTo(MISMATCH);
    }

    @Test
    void aChangedTable_isRefused() {
        Map<String, byte[]> changed = PackFiles.of(pack);
        changed.put("findings.csv", PackFiles.text(changed, "findings.csv").replace(",OPEN,", ",RESOLVED,")
                .getBytes(StandardCharsets.UTF_8));

        assertThat(script.run(Map.of(), script.save(PackFiles.zip(changed)).toString(), digest).exitCode())
                .isEqualTo(MISMATCH);
    }

    /** The digest comes from the audit trail and the key from itgc-controls, both as the auditor. */
    @Test
    void theAuditorNeedsNobodyElse() throws IOException {
        Result opened = script.run(gateway(OK, "{\"key\":\"" + TestPeriods.KEY.hex() + "\"}"), OPEN, PEOPLE, file);

        assertThat(opened.exitCode()).as(opened.output()).isEqualTo(VERIFIED);
        assertThat(opened.output()).contains("is the one recorded: " + digest, TestPeriods.LOGIN_IN_ID);
        assertThat(requests).anySatisfy(request -> assertThat(request).contains(
                        "/api/v1/itgc/evidence-packs/" + pack.summary().id() + "/key-reveals", "AUDIT_SAMPLING"))
                .anySatisfy(request -> assertThat(request).contains("eventType=ItgcEvidencePackGenerated",
                        "reason=EVIDENCE_VERIFICATION"))
                .noneSatisfy(request -> assertThat(request).contains("amlsupervisor1"));
    }

    @Test
    void onceTheKeyIsDestroyed_thePackIsStillProved() throws IOException {
        Result notOpened = script.run(gateway(CONFLICT, NOT_KEPT), OPEN, PEOPLE, file);

        assertThat(notOpened.exitCode()).as(notOpened.output()).isEqualTo(VERIFIED_BUT_NOT_OPENED);
        assertThat(notOpened.output()).contains("complete and unchanged", "The people cannot be read any more")
                .doesNotContain(TestPeriods.LOGIN_IN_ID);
    }

    @Test
    void aPartOfAnotherTypeOfPack_isNotFoundInIt() {
        Result notes = script.run(Map.of(KEY, TestPeriods.KEY.hex()), OPEN, "notes", file, digest);

        assertThat(notes.exitCode()).isEqualTo(VERIFIED_BUT_NOT_OPENED);
        assertThat(notes.output()).contains("The pack has no encrypted notes.");
    }

    /**
     * Keycloak, the audit trail and itgc-controls in one: a token, the recorded digest and an answer for the key. The
     * digest is on the second page, of the list the first page began.
     */
    private Map<String, String> gateway(int keyStatus, String keyAnswer) throws IOException {
        String trail = "{\"records\":[{\"message\":{\"payload\":{\"packId\":\"%s\",\"manifestSha256\":\"%s\"}}}]}"
                .formatted(pack.summary().id(), digest);
        gateway = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        gateway.createContext("/", exchange -> {
            String path = exchange.getRequestURI().toString();
            requests.add(path + " " + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            boolean key = path.endsWith("/key-reveals");
            String answer = "{\"access_token\":\"a-token\",\"status\":\"VALID\"}";
            if (path.startsWith("/audit/records")) {
                answer = path.contains("&page=1&upTo=" + LIST_END) ? trail : FIRST_PAGE;
            }
            byte[] body = (key ? keyAnswer : answer).getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(key ? keyStatus : OK, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        gateway.start();
        String address = "http://127.0.0.1:" + gateway.getAddress().getPort();
        return Map.of("GATEWAY_URL", address, "KEYCLOAK_URL", address, "COREBANK_DEMO_USER_PASSWORD", "not-a-secret");
    }
}
