package io.github.egeozdemirr.corebank.itgc.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.contracts.ContractSchemaValidator;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.evidence.Sha256;
import io.github.egeozdemirr.corebank.itgc.application.AccessReviewRecorder;
import io.github.egeozdemirr.corebank.itgc.application.AccessReviews;
import io.github.egeozdemirr.corebank.itgc.application.ControlRuns;
import io.github.egeozdemirr.corebank.itgc.application.EvidenceKeyService;
import io.github.egeozdemirr.corebank.itgc.application.EvidenceKeys;
import io.github.egeozdemirr.corebank.itgc.application.EvidencePackEvents;
import io.github.egeozdemirr.corebank.itgc.application.EvidencePackService;
import io.github.egeozdemirr.corebank.itgc.application.EvidencePacks;
import io.github.egeozdemirr.corebank.itgc.domain.control.AuditPeriod;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlRun;
import io.github.egeozdemirr.corebank.itgc.domain.pack.EvidenceKey;
import io.github.egeozdemirr.corebank.itgc.domain.pack.EvidencePack;
import io.github.egeozdemirr.corebank.itgc.domain.pack.EvidencePackException;
import io.github.egeozdemirr.corebank.itgc.domain.pack.KeyDestruction;
import io.github.egeozdemirr.corebank.itgc.domain.pack.PackSummary;
import io.github.egeozdemirr.corebank.itgc.domain.pack.RevealReason;
import io.github.egeozdemirr.corebank.itgc.domain.review.AccessDecision;
import io.github.egeozdemirr.corebank.itgc.domain.review.AccessReview;
import io.github.egeozdemirr.corebank.itgc.domain.review.ReviewVerdict;
import io.github.egeozdemirr.corebank.itgc.support.PackFiles;
import io.github.egeozdemirr.corebank.itgc.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.itgc.support.TestPeriods;
import io.github.egeozdemirr.corebank.itgc.support.TestReviews;
import io.github.egeozdemirr.corebank.itgc.support.TestRuns;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;

/** Evidence packs in PostgreSQL: made from the record, kept for good, and their keys destroyed only when due. */
@SpringBootTest
@Import(PostgresContainerConfiguration.class)
class EvidencePacksIT {

    /** Not the one whose runs the test of the period's start dates in the future. */
    private static final ControlId OTHER_CONTROL = new ControlId("ITGC-DAT-01");
    private static final String AUDITOR = "id-auditor1";
    private static final Duration MORE_THAN_EIGHT_YEARS = Duration.ofDays(2923);
    private static final Duration ALMOST_EIGHT_YEARS = Duration.ofDays(2921);

    @Autowired
    private EvidencePackService service;

    @Autowired
    private EvidenceKeyService keyService;

    @Autowired
    private EvidencePacks packs;

    @Autowired
    private EvidenceKeys keys;

    @Autowired
    private EvidencePackEvents events;

    @Autowired
    private ControlRuns runs;

    @Autowired
    private AccessReviews reviews;

    @Autowired
    private AccessReviewRecorder recorder;

    @Autowired
    private AuditPeriod period;

    @Autowired
    private Clock clock;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void aPackHoldsThePeriodsRecord_andItsDigestAndKeyUseAreAnnounced() {
        ControlRun run = TestRuns.concluded(OTHER_CONTROL, clock.instant(), TestRuns.conflict(1));
        runs.add(run);
        ControlRun unanswered = TestRuns.withoutSource(OTHER_CONTROL, clock.instant());
        runs.add(unanswered);
        AccessReview review = TestReviews.opened(clock.instant());
        recorder.open(review);

        PackSummary made = service.make(AUDITOR);

        EvidencePack pack = service.get(made.id());
        assertThat(pack.summary()).isEqualTo(made);
        assertThat(made.coversFrom()).isEqualTo(period.startsAt());
        assertThat(service.latest(1)).containsExactly(made);
        Map<String, byte[]> files = PackFiles.of(pack);
        assertThat(Sha256.hexOf(files.get("manifest.json"))).isEqualTo(made.manifestSha256());
        assertThat(PackFiles.text(files, "runs.csv")).contains(run.id().toString(), unanswered.id().toString());
        assertThat(PackFiles.text(files, "populations.csv")).as("of the latest run with a verdict")
                .contains(run.id().toString()).doesNotContain(unanswered.id().toString());
        assertThat(PackFiles.text(files, "access-decisions.csv")).contains(review.id().toString());

        EvidenceKey key = keyService.reveal(made.id(), RevealReason.AUDIT_SAMPLING, AUDITOR);
        assertThat(announced(made.id())).satisfiesExactly(
                generated -> {
                    assertThat(problems(EventCatalog.ITGC_EVIDENCE_PACK_GENERATED_V1, generated)).isEmpty();
                    assertThat(generated).contains(made.manifestSha256());
                },
                revealed -> {
                    assertThat(problems(EventCatalog.ITGC_EVIDENCE_KEY_REVEALED_V1, revealed)).isEmpty();
                    assertThat(revealed).contains(AUDITOR, "AUDIT_SAMPLING").doesNotContain(key.hex());
                });
    }

    @Test
    void whatThePeriodDoesNotCover_isLeftOut() {
        Instant start = Instant.parse("2030-01-01T00:00:00Z");
        runs.add(TestRuns.concluded(TestRuns.SOD, start.minusSeconds(1)));
        ControlRun run = TestRuns.concluded(TestRuns.SOD, start);
        runs.add(run);
        AccessReview earlier = TestReviews.opened(start.minusSeconds(2));
        recorder.open(earlier);
        AccessReview decidedLater = TestReviews.opened(start.minusSeconds(1));
        recorder.open(decidedLater);

        assertThat(runs.finishedSince(start)).extracting(summary -> summary.id()).containsExactly(run.id());
        assertThat(runs.latestConcluded(TestRuns.SOD, start)).get().extracting(ControlRun::id).isEqualTo(run.id());
        assertThat(runs.latestConcluded(TestRuns.SOD, start.plusSeconds(1))).isEmpty();
        assertThat(reviews.activeSince(start)).isEmpty();

        recorder.decide(decidedLater.id(), new AccessDecision(
                TestReviews.APPROVER, ReviewVerdict.KEEP, TestReviews.REASON, TestReviews.REVIEWER, start),
                TestReviews.rolesOf(TestReviews.REVIEWER));
        assertThat(reviews.activeSince(start)).extracting(AccessReview::id).containsExactly(decidedLater.id());
    }

    @Test
    void theKeyIsStoredEncrypted_forItsPackOnly() {
        UUID first = keep(clock.instant());
        UUID second = keep(clock.instant());

        assertThat(new String(jdbc.sql("SELECT encrypted_key FROM itgc_evidence_key WHERE pack_id = :id")
                .param("id", first).query(byte[].class).single(), StandardCharsets.ISO_8859_1))
                .doesNotContain(TestPeriods.KEY.hex());
        UUID forged = keepPack(clock.instant());
        jdbc.sql("""
                INSERT INTO itgc_evidence_key (pack_id, encrypted_key)
                SELECT :forged, encrypted_key FROM itgc_evidence_key WHERE pack_id = :second""")
                .param("forged", forged).param("second", second).update();
        assertThat(keys.keyOf(second)).map(EvidenceKey::hex).contains(TestPeriods.KEY.hex());
        assertThatThrownBy(() -> keys.keyOf(forged)).isInstanceOf(RuntimeException.class);
    }

    @Test
    void onlyTheKeyOfAnOldPackIsDestroyed_andThePackStays() {
        UUID old = keep(clock.instant().minus(MORE_THAN_EIGHT_YEARS));
        UUID younger = keep(clock.instant().minus(ALMOST_EIGHT_YEARS));

        assertThat(keyService.destroyDue(10)).isOne();

        assertThat(keys.keyOf(old)).isEmpty();
        assertThat(keys.keyOf(younger)).isPresent();
        assertThat(packs.find(old)).isPresent();
        assertThat(announced(old)).singleElement().satisfies(event -> {
            assertThat(problems(EventCatalog.ITGC_EVIDENCE_KEY_DESTROYED_V1, event)).isEmpty();
            assertThat(event).contains(KeyDestruction.ACTOR);
        });
        assertThatThrownBy(() -> keyService.reveal(old, RevealReason.AUDIT_SAMPLING, AUDITOR))
                .isInstanceOf(EvidencePackException.class);
    }

    /** Past the application: neither a pack nor a key can be changed, and no key goes before its time. */
    @ParameterizedTest
    @ValueSource(strings = {"UPDATE itgc_evidence_pack SET created_by = 'x'", "DELETE FROM itgc_evidence_pack",
        "UPDATE itgc_evidence_key SET encrypted_key = 'x'", "DELETE FROM itgc_evidence_key",
        "TRUNCATE itgc_evidence_key", "TRUNCATE itgc_evidence_pack CASCADE"})
    void theDatabaseRefusesEveryOtherChange(String change) {
        keep(clock.instant().minus(ALMOST_EIGHT_YEARS));

        assertThatThrownBy(() -> jdbc.sql(change).update()).isInstanceOf(DataAccessException.class)
                .hasMessageMatching("(?s).*(append-only|never changed|not due for destruction).*");
    }

    @Test
    void nothingIsAnnouncedOutsideATransaction() {
        KeyDestruction destruction = new KeyDestruction(UUID.randomUUID(), clock.instant(), clock.instant());

        assertThatThrownBy(() -> events.keyDestroyed(destruction))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    private UUID keep(Instant createdAt) {
        UUID id = keepPack(createdAt);
        keys.add(id, TestPeriods.KEY);
        return id;
    }

    private UUID keepPack(Instant createdAt) {
        UUID id = UUID.randomUUID();
        packs.add(new EvidencePack(new PackSummary(id, period.version(), createdAt.minusSeconds(1),
                TestPeriods.CREATED_BY, createdAt, "0".repeat(64)), new byte[] {1}));
        return id;
    }

    private List<String> announced(UUID packId) {
        return jdbc.sql("SELECT payload_ciphertext FROM outbox_event WHERE aggregate_id = :id ORDER BY sequence_number")
                .param("id", packId).query(byte[].class).list().stream()
                .map(event -> new String(event, StandardCharsets.UTF_8)).toList();
    }

    private static List<String> problems(EventCatalog event, String json) {
        return new ContractSchemaValidator().validate(event, json).stream().map(Object::toString).toList();
    }
}
