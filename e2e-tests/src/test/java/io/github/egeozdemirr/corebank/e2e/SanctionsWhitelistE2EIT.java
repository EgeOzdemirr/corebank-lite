package io.github.egeozdemirr.corebank.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.e2e.support.AmlClient;
import io.github.egeozdemirr.corebank.e2e.support.CorebankClient;
import io.github.egeozdemirr.corebank.e2e.support.CorebankClient.Response;
import io.github.egeozdemirr.corebank.e2e.support.CorebankEnvironment;
import io.github.egeozdemirr.corebank.e2e.support.Databases;
import io.github.egeozdemirr.corebank.e2e.support.KafkaClient;
import io.github.egeozdemirr.corebank.e2e.support.PersonalData;
import io.github.egeozdemirr.corebank.e2e.support.SyntheticTckn;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.Container.ExecResult;

/**
 * A false sanctions match from its alert to its suppression (ADR-0031, K15), with the real services, rights and logins:
 * a payment to a name on the synthetic list raises an alert, an analyst proposes it for the whitelist, only a
 * supervisor can approve it, and later payments are suppressed on the record instead of raising alerts. The decisions
 * and the openings of the note, an auditor's too, reach the audit trail; the note reaches no log and no topic.
 */
@Tag("aml")
class SanctionsWhitelistE2EIT {

    private static final Duration EVENTUAL = Duration.ofSeconds(90);
    private static final Duration BETWEEN_PAYMENTS = Duration.ofSeconds(3);
    /** On the synthetic OFAC list in aml-monitor's image; no real person. */
    private static final String LISTED_NAME = "Kerem Ali Yaptirimoglu";
    private static final String NOTE = "Synthetic passport shows 1991, the listed person was born in 1962.";
    private static final String ANALYST = "amlanalyst1";
    private static final String SUPERVISOR = "amlsupervisor1";
    private static final String AUDITOR = "auditor1";
    private static final String SUPPRESSIONS = "banking.aml.suppressions.v1";
    private static final String KAFKA_ADMIN = "admin";
    private static final int CREATED = 201;
    private static final int ACCEPTED = 202;
    private static final int OK = 200;
    private static final int FORBIDDEN = 403;

    private final CorebankEnvironment environment = CorebankEnvironment.get();
    private final CorebankClient client = new CorebankClient(environment);
    private final AmlClient aml = new AmlClient(client);
    private final Databases databases = environment.databases();
    private final PersonalData personalData = new PersonalData();

    @Test
    void anApprovedFalseMatch_raisesNoMoreAlerts_andEveryStepIsOnRecord() {
        personalData.remember(NOTE);
        Response source = client.openAccount(personalData.remember("Selin Sentetik Ödeyen"),
                personalData.remember(SyntheticTckn.next()), "5000.00");
        Response target = client.openAccount(personalData.remember("Kerem Sentetik Benzer"),
                personalData.remember(SyntheticTckn.next()), "100.00");
        assertThat(source.status()).as(source.body().toString()).isEqualTo(CREATED);
        assertThat(target.status()).as(target.body().toString()).isEqualTo(CREATED);
        String targetAccount = target.text("accountId");
        pay(source, target);
        await().atMost(EVENTUAL).until(() -> !aml.undecidedAlertsOnAccount(ANALYST, targetAccount).isEmpty());

        Response proposed = client.proposeWhitelistEntryAs(ANALYST,
                aml.undecidedAlertsOnAccount(ANALYST, targetAccount).getFirst(), NOTE);
        assertThat(proposed.status()).as(proposed.body().toString()).isEqualTo(CREATED);
        String entry = proposed.text("whitelistEntryId");
        assertThat(client.approveWhitelistEntryAs(ANALYST, entry).status()).isEqualTo(FORBIDDEN);
        Response note = client.revealWhitelistNoteAs(SUPERVISOR, entry, "DECISION_REVIEW");
        assertThat(note.text("note")).isEqualTo(NOTE);
        Response approved = client.approveWhitelistEntryAs(SUPERVISOR, entry);
        assertThat(approved.status()).as(approved.body().toString()).isEqualTo(OK);

        assertSuppressed(source, target, entry);
        Response audited = assertAuditorOpensTheNoteOfTheRecordedDecision(approved, entry);
        await().atMost(EVENTUAL).untilAsserted(() -> assertThat(databases.auditRecordsOfCorrelations(
                proposed.correlationId(), note.correlationId(), approved.correlationId(),
                audited.correlationId()))
                .extracting(record -> record.get("event_type")).containsExactlyInAnyOrder("AmlWhitelistEntryChanged",
                        "AmlWhitelistNoteRevealed", "AmlWhitelistEntryChanged", "AmlWhitelistNoteRevealed"));
        personalData.assertNotLogged(environment);
    }

    /** The auditor needs nobody of the AML staff: the audit trail names the entry, and its note opens by that id. */
    private Response assertAuditorOpensTheNoteOfTheRecordedDecision(Response approved, String entry) {
        await().atMost(EVENTUAL).untilAsserted(() -> assertThat(client.auditRecordsOf(approved.correlationId()).body()
                .toString()).contains(entry));
        assertThat(client.approveWhitelistEntryAs(AUDITOR, entry).status()).isEqualTo(FORBIDDEN);
        Response opened = client.revealWhitelistNoteAs(AUDITOR, entry, "AUDIT_SAMPLING");
        assertThat(opened.status()).as(opened.body().toString()).isEqualTo(OK);
        assertThat(opened.text("note")).isEqualTo(NOTE);
        return opened;
    }

    /** Detection reads the approval from Kafka on its own, so payments go out until one meets it. */
    private void assertSuppressed(Response source, Response target, String whitelistEntry) {
        try (KafkaClient kafka = KafkaClient.start(environment)) {
            String admin = KafkaClient.scram(KAFKA_ADMIN, environment.kafkaAdminPassword());
            await().atMost(EVENTUAL).pollInterval(BETWEEN_PAYMENTS).untilAsserted(() -> {
                pay(source, target);
                ExecResult read = kafka.consumeAll(admin, SUPPRESSIONS, "e2e-suppressions-" + UUID.randomUUID());
                assertThat(read.getStdout()).contains("\"whitelistEntryId\":\"" + whitelistEntry + "\"")
                        .doesNotContain(personalData.values().toArray(String[]::new));
            });
        }
    }

    private void pay(Response source, Response target) {
        Response transfer = client.createTransfer(source.text("accountId"), target.text("iban"), LISTED_NAME, "10.00");
        assertThat(transfer.status()).as(transfer.body().toString()).isIn(CREATED, ACCEPTED);
    }
}
