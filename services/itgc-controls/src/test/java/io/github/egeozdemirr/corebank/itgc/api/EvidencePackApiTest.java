package io.github.egeozdemirr.corebank.itgc.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.itgc.application.EvidenceKeyService;
import io.github.egeozdemirr.corebank.itgc.application.EvidencePackService;
import io.github.egeozdemirr.corebank.itgc.application.GatherPeriodEvidenceService;
import io.github.egeozdemirr.corebank.itgc.application.KeyRetention;
import io.github.egeozdemirr.corebank.itgc.domain.pack.EvidencePack;
import io.github.egeozdemirr.corebank.itgc.domain.pack.PackSummary;
import io.github.egeozdemirr.corebank.itgc.infrastructure.security.SecurityConfig;
import io.github.egeozdemirr.corebank.itgc.support.InMemoryEvidencePacks;
import io.github.egeozdemirr.corebank.itgc.support.TestPeriods;
import io.github.egeozdemirr.corebank.itgc.support.TestTokenConfiguration;
import io.github.egeozdemirr.corebank.itgc.support.TestTokens;
import io.github.egeozdemirr.corebank.security.ProblemDetailSecurityHandler;
import io.github.egeozdemirr.corebank.security.TokenProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** Evidence packs over HTTP with the production security rules: who has one made, reads it and gets its key. */
@WebMvcTest(EvidencePackController.class)
@Import(EvidencePackApiTest.Configuration.class)
class EvidencePackApiTest {

    private static final String PACKS = "/api/v1/itgc/evidence-packs";
    private static final String SAMPLING = "{\"reasonCode\": \"AUDIT_SAMPLING\"}";
    private static final String DIGEST = "ab".repeat(32);
    private static final byte[] CONTENT = {'P', 'K'};

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private InMemoryEvidencePacks packs;

    @ParameterizedTest
    @ValueSource(strings = {"ITGC_REVIEWER", "AUDIT_READ"})
    void theReviewerAndTheAuditorHaveOneMade_andReadIt(String role) {
        assertThat(post(PACKS, null, role)).hasStatus(HttpStatus.CREATED).bodyJson()
                .extractingPath("$.createdBy").isEqualTo("person-1");

        UUID id = keep();
        assertThat(get(PACKS + "?limit=100", role)).hasStatusOk().bodyJson().extractingPath("$.packs[*].id").asArray()
                .contains(id.toString());
        assertThat(get(PACKS + "/" + id, role)).hasStatusOk().hasHeader("X-Evidence-Manifest-SHA256", DIGEST)
                .hasHeader(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"itgc-" + id + ".zip\"")
                .body().isEqualTo(CONTENT);
    }

    @ParameterizedTest
    @ValueSource(strings = {"INFOSEC_OFFICER", "USER_ADMIN", "AML_SUPERVISOR", "ITGC_COLLECTOR"})
    void nobodyElseDoes(String role) {
        assertThat(post(PACKS, null, role)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(get(PACKS, role)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(get(PACKS + "/" + keep(), role)).hasStatus(HttpStatus.FORBIDDEN);
    }

    /** The reviewer decided in the reviews themself; the key is for whoever audits that. */
    @Test
    void onlyAnAuditorIsGivenTheKey_andSaysWhy() {
        String key = PACKS + "/" + keep() + "/key-reveals";

        assertThat(post(key, SAMPLING, "ITGC_REVIEWER")).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(post(key, "{}", "AUDIT_READ")).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(post(key, "{\"reasonCode\": \"CURIOSITY\"}", "AUDIT_READ")).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(post(key, SAMPLING, "AUDIT_READ")).hasStatusOk().bodyJson()
                .extractingPath("$.key").isEqualTo(TestPeriods.KEY.hex());
    }

    @Test
    void aDestroyedKeyAndAnUnknownPack_areToldApart() {
        UUID withoutKey = keepPack();

        assertThat(post(PACKS + "/" + withoutKey + "/key-reveals", SAMPLING, "AUDIT_READ"))
                .hasStatus(HttpStatus.CONFLICT).bodyJson().extractingPath("$.errorCode")
                .isEqualTo("EVIDENCE_KEY_NOT_KEPT");
        assertThat(post(PACKS + "/" + UUID.randomUUID() + "/key-reveals", SAMPLING, "AUDIT_READ"))
                .hasStatus(HttpStatus.NOT_FOUND);
        assertThat(get(PACKS + "/" + UUID.randomUUID(), "AUDIT_READ")).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void theKeyReachesNoLogThroughToString() {
        assertThat(new EvidenceKeyResponse(UUID.randomUUID(), TestPeriods.KEY.hex()).toString())
                .doesNotContain(TestPeriods.KEY.hex());
    }

    private UUID keep() {
        UUID id = keepPack();
        packs.add(id, TestPeriods.KEY);
        return id;
    }

    private UUID keepPack() {
        UUID id = UUID.randomUUID();
        packs.add(new EvidencePack(new PackSummary(id, 1, TestPeriods.CREATED_AT.minusSeconds(1),
                TestPeriods.CREATED_BY, TestPeriods.CREATED_AT, DIGEST), CONTENT));
        return id;
    }

    private MvcTestResult post(String path, String body, String role) {
        MockMvcTester.MockMvcRequestBuilder request = mvc.post().uri(path)
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(TestTokens.staff("person-1", role)));
        return body == null ? request.exchange()
                : request.contentType(MediaType.APPLICATION_JSON).content(body).exchange();
    }

    private MvcTestResult get(String path, String role) {
        return mvc.get().uri(path).header(HttpHeaders.AUTHORIZATION,
                TestTokens.bearer(TestTokens.staff("person-1", role))).exchange();
    }

    @TestConfiguration(proxyBeanMethods = false)
    @EnableConfigurationProperties(TokenProperties.class)
    @Import({SecurityConfig.class, ProblemDetailSecurityHandler.class, TestTokenConfiguration.class})
    static class Configuration {

        private static final Clock CLOCK = Clock.fixed(TestPeriods.CREATED_AT, ZoneOffset.UTC);

        @Bean
        InMemoryEvidencePacks packs() {
            return new InMemoryEvidencePacks();
        }

        /** What a pack holds is ZipEvidencePackFormatTest's; here it is two bytes. */
        @Bean
        EvidencePackService evidencePackService(InMemoryEvidencePacks packs) {
            GatherPeriodEvidenceService evidence = Mockito.mock(GatherPeriodEvidenceService.class);
            return new EvidencePackService(evidence, (gathered, key) -> new EvidencePack(new PackSummary(
                    UUID.randomUUID(), 1, TestPeriods.CREATED_AT.minusSeconds(1), "person-1",
                    TestPeriods.CREATED_AT, DIGEST), CONTENT), packs, packs, packs, CLOCK);
        }

        @Bean
        EvidenceKeyService evidenceKeyService(InMemoryEvidencePacks packs) {
            return new EvidenceKeyService(packs, packs, packs, new KeyRetention(Duration.ofDays(2922)), CLOCK);
        }
    }
}
