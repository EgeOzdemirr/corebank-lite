package io.github.egeozdemirr.corebank.aml.infrastructure.casework;

import static io.github.egeozdemirr.corebank.aml.support.TestCasework.ANALYST;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.COLLEAGUE;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.NOTE;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.PARTIES;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.SUPERVISOR;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.TEXT;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.account;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.aml.application.AccountCustomers;
import io.github.egeozdemirr.corebank.aml.application.AccountHolders;
import io.github.egeozdemirr.corebank.aml.application.AlertParties;
import io.github.egeozdemirr.corebank.aml.application.ClosureBacklog;
import io.github.egeozdemirr.corebank.aml.application.DecideClosureService;
import io.github.egeozdemirr.corebank.aml.application.DismissAlertService;
import io.github.egeozdemirr.corebank.aml.application.DraftReportService;
import io.github.egeozdemirr.corebank.aml.application.HeldParties;
import io.github.egeozdemirr.corebank.aml.application.Page;
import io.github.egeozdemirr.corebank.aml.application.PageQuery;
import io.github.egeozdemirr.corebank.aml.application.ReadCaseworkService;
import io.github.egeozdemirr.corebank.aml.application.ReadCaseworkService.CaseFile;
import io.github.egeozdemirr.corebank.aml.application.ReadEvidencePackService;
import io.github.egeozdemirr.corebank.aml.application.RevealCaseDataService;
import io.github.egeozdemirr.corebank.aml.application.ReviewDismissalService;
import io.github.egeozdemirr.corebank.aml.application.StoreAlertService;
import io.github.egeozdemirr.corebank.aml.application.WorkCaseService;
import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.alert.DetectionWindow;
import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.domain.casework.AlertStatus;
import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseAction;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseStatus;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseStep;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureOutcome;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureReason;
import io.github.egeozdemirr.corebank.aml.domain.casework.Dismissal;
import io.github.egeozdemirr.corebank.aml.domain.casework.DismissalReason;
import io.github.egeozdemirr.corebank.aml.domain.casework.ReportDraft;
import io.github.egeozdemirr.corebank.aml.domain.casework.ReturnReason;
import io.github.egeozdemirr.corebank.aml.domain.casework.ReviewVerdict;
import io.github.egeozdemirr.corebank.aml.domain.casework.StepNote;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriageRefusedException;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriagedAlert;
import io.github.egeozdemirr.corebank.aml.domain.casework.UndecidedAlertsException;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePack;
import io.github.egeozdemirr.corebank.aml.domain.party.AlertPartyState;
import io.github.egeozdemirr.corebank.aml.domain.party.AlertedParties;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyName;
import io.github.egeozdemirr.corebank.aml.domain.party.TransferParties;
import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerId;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleSet;
import io.github.egeozdemirr.corebank.aml.domain.rule.SanctionsScreeningParameters;
import io.github.egeozdemirr.corebank.aml.domain.rule.StructuringParameters;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.AccountHolder;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListEntryDigest;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsAlert;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsMatch;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.Similarity;
import io.github.egeozdemirr.corebank.aml.domain.staff.DataReader;
import io.github.egeozdemirr.corebank.aml.domain.staff.InvalidNoteException;
import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import io.github.egeozdemirr.corebank.aml.domain.staff.RevealReason;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import io.github.egeozdemirr.corebank.aml.domain.viewing.Viewer;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistSubject;
import io.github.egeozdemirr.corebank.aml.infrastructure.persistence.JdbcPersonalDataKeys;
import io.github.egeozdemirr.corebank.aml.support.KafkaContainerConfiguration;
import io.github.egeozdemirr.corebank.aml.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.aml.support.RecordedViews;
import io.github.egeozdemirr.corebank.aml.support.TestRules;
import io.github.egeozdemirr.corebank.aml.support.TestWhitelist;
import io.github.egeozdemirr.corebank.aml.support.TopicClient;
import io.github.egeozdemirr.corebank.contracts.ContractSchemaValidator;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.kafka.KafkaContainer;

/**
 * Triage and cases against a real database and broker (ADR-0032): what is stored is read back, repeats of a sanctions
 * match meet their case even while it is being opened, every step is published, notes are stored encrypted only, and
 * the database refuses what the domain would refuse.
 */
@SpringBootTest
@Import({PostgresContainerConfiguration.class, KafkaContainerConfiguration.class})
class CaseworkIT {

    private static final int REPEATS = 12;
    private static final int WRITERS = 4;
    private static final PageQuery FIRST_PAGE = new PageQuery(0, 100);
    private static final Viewer VIEWER = RecordedViews.investigating(SUPERVISOR);

    @Autowired
    private KafkaContainer kafka;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private RuleSet rulesInForce;
    @Autowired
    private StoreAlertService alertStore;
    @Autowired
    private DismissAlertService dismissals;
    @Autowired
    private ReviewDismissalService reviews;
    @Autowired
    private WorkCaseService work;
    @Autowired
    private DecideClosureService closures;
    @Autowired
    private ReadCaseworkService reads;
    @Autowired
    private RevealCaseDataService reveals;
    @Autowired
    private AlertParties alertParties;
    @Autowired
    private HeldParties heldParties;
    @Autowired
    private AccountHolders holders;
    @Autowired
    private AccountCustomers customers;
    @Autowired
    private DraftReportService reports;
    @Autowired
    private ReadEvidencePackService evidence;
    @Autowired
    private ClosureBacklog backlog;
    @Autowired
    private MeterRegistry meters;
    @Autowired
    private JdbcPersonalDataKeys keys;
    @Autowired
    private Clock clock;

    private final ContractSchemaValidator contracts = new ContractSchemaValidator();
    private final AccountId account = account();

    @Test
    void aSanctionsCase_isReadBackAsItWasDecided_andEveryStepIsPublished() {
        AlertId first = sanctionsAlert();
        AmlCase opened = work.open(first, ANALYST);
        AlertId repeat = sanctionsAlert();
        work.assign(opened.id(), COLLEAGUE);
        AmlCase pending = work.proposeClosure(opened.id(), ClosureOutcome.FALSE_POSITIVE,
                ClosureReason.NOT_THE_LISTED_PARTY, NOTE, COLLEAGUE);
        AmlCase returned = closures.sendBack(opened.id(), pending.version(), ReturnReason.INSUFFICIENT_EVIDENCE, NOTE,
                SUPERVISOR);
        work.recordNote(opened.id(), NOTE, COLLEAGUE);
        AmlCase again = work.proposeClosure(opened.id(), ClosureOutcome.FALSE_POSITIVE,
                ClosureReason.NOT_THE_LISTED_PARTY, NOTE, COLLEAGUE);
        AmlCase closed = closures.approve(opened.id(), again.version(), SUPERVISOR);

        CaseFile file = reads.caseFile(opened.id(), VIEWER);
        assertThat(file.amlCase()).isEqualTo(closed);
        assertThat(closed.analysts()).containsExactlyInAnyOrder(ANALYST, COLLEAGUE);
        assertThat(returned.proposal()).isEmpty();
        assertThat(file.steps()).extracting(CaseStep::action).containsExactly(CaseAction.OPENED,
                CaseAction.REPEATS_COLLECTED, CaseAction.ASSIGNED, CaseAction.CLOSURE_PROPOSED,
                CaseAction.CLOSURE_RETURNED, CaseAction.NOTE_ADDED, CaseAction.CLOSURE_PROPOSED, CaseAction.CLOSED);
        assertThat(file.steps().get(1).alerts()).containsExactly(repeat);
        assertThat(file.steps().get(4).reason()).contains(ReturnReason.INSUFFICIENT_EVIDENCE);
        assertThat(reads.alert(first, VIEWER).alert().inCase()).contains(opened.id());
        assertThat(reads.casesWithStatus(CaseStatus.CLOSED, FIRST_PAGE, VIEWER).items()).contains(closed);

        List<String> events = published(EventCatalog.AML_CASE_CHANGED_V1, file.steps().size());
        assertThat(events).hasSize(file.steps().size());
        assertThat(events.getLast()).contains("\"status\":\"CLOSED\"", "\"closedBy\":\"" + SUPERVISOR.value() + "\"",
                "\"proposedBy\":\"" + COLLEAGUE.value() + "\"");
        assertThat(events.get(1)).contains("system:aml-case-collection", repeat.toString());
    }

    @Test
    void aDismissal_isReadBack_reviewed_andPublished() {
        AlertId alert = alert();
        Dismissal dismissal = dismissals.dismiss(alert, DismissalReason.EXPECTED_ACTIVITY, NOTE, ANALYST);

        assertThat(reads.alert(alert, VIEWER).alert().dismissal()).contains(dismissal);
        assertThat(reads.alertsWithStatus(AlertStatus.DISMISSED, FIRST_PAGE, VIEWER).items())
                .extracting(TriagedAlert::id)
                .contains(alert);
        assertThat(published(EventCatalog.AML_ALERT_TRIAGED_V1, 1)).singleElement().asString()
                .contains("\"decision\":\"DISMISSED\"", alert.toString());
    }

    @Test
    void anOverturnedDismissal_isQueuedAgain_andJoinsACase() {
        AlertId alert = sampledDismissal();
        assertThat(reads.dismissalsAwaitingReview(FIRST_PAGE, VIEWER).items()).extracting(TriagedAlert::id)
                .contains(alert);

        Dismissal reviewed = reviews.review(alert, ReviewVerdict.OVERTURNED, SUPERVISOR);

        assertThat(reads.alert(alert, VIEWER).alert().dismissal()).contains(reviewed);
        assertThat(reads.dismissalsAwaitingReview(FIRST_PAGE, VIEWER).items()).extracting(TriagedAlert::id)
                .doesNotContain(alert);
        assertThat(reads.alert(alert, VIEWER).alert().status()).isEqualTo(AlertStatus.NEW);
        work.open(alert, COLLEAGUE);
        assertThat(reads.alert(alert, VIEWER).alert().status()).isEqualTo(AlertStatus.IN_CASE);
        assertThat(published(EventCatalog.AML_ALERT_TRIAGED_V1, dismissalsOnAccount() + 1)).last().asString()
                .contains("DISMISSAL_OVERTURNED", SUPERVISOR.value());
    }

    @Test
    void whatACaseProtects_isOpenedInFull_andTheOpeningPublished() {
        AlertId alert = alert();
        TransferId transfer = reads.alert(alert, VIEWER).alert().alert().transfers().getFirst();
        AmlCase opened = work.open(alert, ANALYST);
        work.assign(opened.id(), ANALYST);
        AmlCase noted = work.recordNote(opened.id(), NOTE, ANALYST);
        DataReader analyst = new DataReader(ANALYST, false);
        assertThat(reads.alert(alert, VIEWER).parties())
                .containsExactly(AlertedParties.without(transfer, AlertPartyState.PENDING));
        alertParties.keep(new TransferParties(transfer, clock.instant(), PARTIES.sourceIban(), PARTIES.targetIban(),
                PARTIES.beneficiaryName()), clock.instant());

        assertThat(reads.alert(alert, VIEWER).parties()).containsExactly(AlertedParties.kept(transfer, PARTIES));
        assertThat(reveals.revealParties(opened.id(), transfer, RevealReason.INVESTIGATION, analyst))
                .isEqualTo(PARTIES);
        assertThat(reveals.revealCaseNotes(opened.id(), RevealReason.INVESTIGATION, analyst))
                .containsExactly(new StepNote(noted.version(), NOTE));
        AlertId dismissed = alert();
        dismissals.dismiss(dismissed, DismissalReason.DATA_ERROR, NOTE, ANALYST);
        assertThat(reveals.revealDismissalNote(dismissed, RevealReason.AUDIT_SAMPLING,
                new DataReader(SUPERVISOR, true))).isEqualTo(NOTE);

        List<String> events = published(EventCatalog.AML_PERSONAL_DATA_REVEALED_V1, 3);
        assertThat(events).hasSize(3).noneSatisfy(event -> assertThat(event)
                .contains(PARTIES.beneficiaryName().value()));
        assertThat(events.getFirst()).contains("TRANSFER_PARTIES", transfer.toString(), ANALYST.value());
        assertThat(events.get(1)).contains("CASE_NOTES");
        assertThat(events.getLast()).contains("DISMISSAL_NOTE", dismissed.toString(), SUPERVISOR.value());
        assertThat(revealed("TRANSFER_PARTIES", RevealReason.INVESTIGATION)).isOne();
        assertThat(revealed("CASE_NOTES", RevealReason.INVESTIGATION)).isOne();
        assertThat(revealed("DISMISSAL_NOTE", RevealReason.AUDIT_SAMPLING)).isOne();
    }

    /** Kept, still held or an account's holder: a stored name is found wherever it is, and only this subject's. */
    @Test
    void aNote_isComparedWithTheStoredNamesOfItsOwnAlertOrCase() {
        AlertId first = alert();
        AlertId second = alert();
        AlertId elsewhere = alert(account());
        Instant now = clock.instant();
        alertParties.keep(partiesOf(first, "Zeynep Örnek"), now);
        heldParties.hold(partiesOf(second, "Mehmet Deneme"), now);
        holders.addIfAbsent(new AccountHolder(account, new EventId(UUID.randomUUID()), Currency.getInstance("TRY"),
                new PartyName("Ayşe Sentetik")), now);
        AmlCase opened = work.open(first, ANALYST);
        work.includeAlert(opened.id(), second, ANALYST);

        List<String> names = List.of("ZEYNEP ÖRNEK", "Deneme, Mehmet", "Ayse Sentetik'in");
        for (String name : names) {
            JustificationNote named = JustificationNote.of("The sale contract was signed by " + name);
            assertThatThrownBy(() -> work.recordNote(opened.id(), named, ANALYST)).as(name)
                    .isInstanceOf(InvalidNoteException.class).hasMessageNotContaining(name);
        }
        JustificationNote ofAnother = JustificationNote.of("The sale contract was signed by Zeynep Örnek");
        assertThat(dismissals.dismiss(elsewhere, DismissalReason.DATA_ERROR, ofAnother, ANALYST).alert())
                .as("a name the alert does not know: the check's limit").isEqualTo(elsewhere);
        work.recordNote(opened.id(), NOTE, ANALYST);
        assertThat(jdbc.sql("SELECT count(*) FROM aml_case_step WHERE case_id = ? AND note IS NOT NULL")
                .param(opened.id().value()).query(Integer.class).single()).as("the refused ones left nothing").isOne();

        List<String> refusals = published(EventCatalog.AML_PARTY_NAME_REFUSED_V1, names.size());
        assertThat(refusals).as("but their refusals, which confirm a name, are on record").hasSameSizeAs(names)
                .allSatisfy(refusal -> assertThat(refusal).contains("\"actorUserId\":\"" + ANALYST.value() + "\"",
                        "\"caseId\":\"" + opened.id() + "\"")
                        .doesNotContainIgnoringCase("örnek", "deneme", "sentetik"));
    }

    private TransferParties partiesOf(AlertId alert, String beneficiary) {
        return new TransferParties(reads.alert(alert, VIEWER).alert().alert().transfers().getFirst(), clock.instant(),
                PARTIES.sourceIban(), PARTIES.targetIban(), new PartyName(beneficiary));
    }

    @Test
    void aCase_examinesTheCustomersAccounts_andWaitsForTheirUndecidedAlerts() {
        AccountId second = account();
        AlertId first = alert();
        AlertId elsewhere = alert(second);
        AlertId stranger = alert(account());
        AmlCase opened = work.open(first, ANALYST);
        assertThat(opened.customer()).as("no opening has arrived").isEmpty();
        assertThat(reads.undecidedAlerts(opened.id(), FIRST_PAGE, VIEWER).items()).isEmpty();

        CustomerId customer = new CustomerId(UUID.randomUUID());
        customers.record(account, customer, clock.instant(), clock.instant());
        customers.record(second, customer, clock.instant(), clock.instant());

        assertThat(reads.caseFile(opened.id(), VIEWER).amlCase().customer()).contains(customer);
        assertThat(reads.undecidedAlerts(opened.id(), FIRST_PAGE, VIEWER).items()).extracting(TriagedAlert::id)
                .containsExactly(elsewhere).doesNotContain(stranger);
        work.assign(opened.id(), ANALYST);
        AmlCase pending = work.proposeClosure(opened.id(), ClosureOutcome.FALSE_POSITIVE, ClosureReason.DATA_ERROR,
                NOTE, ANALYST);
        assertThatThrownBy(() -> closures.approve(opened.id(), pending.version(), SUPERVISOR))
                .isInstanceOf(UndecidedAlertsException.class);
        AmlCase returned = closures.sendBack(opened.id(), pending.version(), ReturnReason.MORE_ALERTS_TO_EXAMINE,
                NOTE, SUPERVISOR);
        work.includeAlert(returned.id(), elsewhere, ANALYST);
        AmlCase again = work.proposeClosure(opened.id(), ClosureOutcome.FALSE_POSITIVE, ClosureReason.DATA_ERROR,
                NOTE, ANALYST);
        assertThat(closures.approve(opened.id(), again.version(), SUPERVISOR).status()).isEqualTo(CaseStatus.CLOSED);

        List<String> events = published(EventCatalog.AML_CASE_CHANGED_V1, 7);
        assertThat(events).as("every step on the first account's partition").hasSize(7);
        assertThat(events.getFirst()).contains("\"customerId\":null");
        assertThat(events.getLast()).contains(customer.value().toString());
    }

    @Test
    void aReportDraft_restsOnTheCasesAlerts_andItsProposalWaitsInTheBacklog() {
        AlertId first = sanctionsAlert();
        AmlCase opened = work.open(first, ANALYST);
        AlertId repeat = sanctionsAlert();
        work.assign(opened.id(), ANALYST);
        AmlCase proposed = work.proposeClosure(opened.id(), ClosureOutcome.STR_DRAFTED, ClosureReason.LISTED_PARTY,
                NOTE, ANALYST);

        ReportDraft draft = reports.draft(opened.id(), VIEWER);

        assertThat(draft.reported()).isEqualTo(proposed);
        assertThat(draft.alerts()).extracting(reported -> reported.alert().id()).containsExactlyInAnyOrder(first,
                repeat);
        assertThat(backlog.proposals()).contains(proposed.proposal().orElseThrow().proposed().at()).isSorted();
    }

    /** The digest in the audit trail is that of the pack the database keeps, and neither can be changed afterwards. */
    @Test
    void aClosure_keepsItsEvidence_andAnnouncesTheDigest() {
        AlertId alert = alert();
        AmlCase opened = work.open(alert, ANALYST);
        work.assign(opened.id(), ANALYST);
        AmlCase pending = work.proposeClosure(opened.id(), ClosureOutcome.STR_DRAFTED,
                ClosureReason.UNEXPLAINED_ACTIVITY, NOTE, ANALYST);
        assertRefused("INSERT INTO aml_evidence_pack (case_id, case_version, manifest_sha256, content) "
                + "SELECT case_id, version, repeat('a', 64), '\\x01' FROM aml_case WHERE case_id = ?",
                opened.id().value());
        AmlCase closed = closures.approve(opened.id(), pending.version(), SUPERVISOR);

        EvidencePack pack = evidence.packOf(opened.id(), VIEWER);
        assertThat(pack.caseVersion()).isEqualTo(closed.version());
        assertThat(pack.approval()).isEqualTo(closed.closed().orElseThrow());
        assertThat(published(EventCatalog.AML_EVIDENCE_PACK_GENERATED_V1, 1)).singleElement().asString()
                .contains(opened.id().toString(), "\"manifestSha256\":\"" + pack.manifestDigest() + "\"");
        assertRefused("UPDATE aml_evidence_pack SET content = '\\x01' WHERE case_id = ?", opened.id().value());
        assertRefused("DELETE FROM aml_evidence_pack WHERE case_id = ?", opened.id().value());
    }

    /** A customer paid by a listed name every day: the closure is approved as proposed, the repeats are on record. */
    @Test
    void repeatsWhileAClosureWaits_joinTheCase_andItClosesAsTheSupervisorSawIt() {
        AmlCase opened = work.open(sanctionsAlert(), ANALYST);
        work.assign(opened.id(), ANALYST);
        AmlCase pending = work.proposeClosure(opened.id(), ClosureOutcome.FALSE_POSITIVE,
                ClosureReason.NOT_THE_LISTED_PARTY, NOTE, ANALYST);
        List<AlertId> repeats = List.of(sanctionsAlert(), sanctionsAlert());

        AmlCase waiting = reads.caseFile(opened.id(), VIEWER).amlCase();
        assertThat(waiting.version()).isEqualTo(pending.version() + repeats.size());
        assertThat(waiting.lastStaffStep()).isEqualTo(pending.version());
        assertThat(waiting.proposal()).isEqualTo(pending.proposal());
        assertThatThrownBy(() -> jdbc.sql("""
                        UPDATE aml_case SET version = version + 1, proposed_outcome = 'STR_DRAFTED'
                         WHERE case_id = :case""").param("case", opened.id().value()).update())
                .isInstanceOf(DataAccessException.class).hasMessageContaining("stays as it was proposed");
        assertThatThrownBy(() -> jdbc.sql("""
                        INSERT INTO aml_case_step (step_id, case_id, number, action, actor, occurred_at)
                        VALUES (gen_random_uuid(), :case, 99, 'ALERTS_ADDED', 'someone', now())""")
                .param("case", opened.id().value()).update())
                .isInstanceOf(DataAccessException.class).hasMessageContaining("only repeats join");

        AmlCase closed = closures.approve(opened.id(), pending.version(), SUPERVISOR);

        assertThat(closed.status()).isEqualTo(CaseStatus.CLOSED);
        assertThat(reads.caseFile(opened.id(), VIEWER).steps()).filteredOn(step -> step.action()
                == CaseAction.REPEATS_COLLECTED).flatExtracting(CaseStep::alerts)
                .containsExactlyElementsOf(repeats);
    }

    /** Without the lock on the match, an alert stored while the case opens would stay in the queue for good. */
    @Test
    void repeatsThatArriveWhileTheCaseIsOpened_allMeetIt() throws Exception {
        AlertId first = sanctionsAlert();
        try (ExecutorService writers = Executors.newFixedThreadPool(WRITERS)) {
            List<Future<AlertId>> arriving = IntStream.range(0, REPEATS)
                    .mapToObj(repeat -> writers.submit(() -> sanctionsAlert(account))).toList();
            AmlCase opened = work.open(first, ANALYST);
            for (Future<AlertId> alert : arriving) {
                assertThat(reads.alert(alert.get(), VIEWER).alert().inCase()).contains(opened.id());
            }
            assertThat(reads.caseFile(opened.id(), VIEWER).steps()).flatExtracting(CaseStep::alerts)
                .hasSize(REPEATS + 1);
        }
    }

    @Test
    void anAlertDismissedAndOpenedAtOnce_getsOneOfTheTwo() throws Exception {
        AlertId alert = alert();
        try (ExecutorService analysts = Executors.newFixedThreadPool(2)) {
            Future<Boolean> dismissed = analysts.submit(() -> succeeds(() -> dismissals.dismiss(alert,
                    DismissalReason.DATA_ERROR, NOTE, ANALYST)));
            Future<Boolean> opened = analysts.submit(() -> succeeds(() -> work.open(alert, COLLEAGUE)));

            assertThat(dismissed.get()).isNotEqualTo(opened.get());
            assertThat(reads.alert(alert, VIEWER).alert().status())
                    .isEqualTo(dismissed.get() ? AlertStatus.DISMISSED : AlertStatus.IN_CASE);
        }
    }

    @Test
    void notes_areStoredEncryptedOnly_andCountedForTheirKey() {
        long protectedBefore = protectedRows();
        AlertId alert = alert();
        dismissals.dismiss(alert, DismissalReason.EXPECTED_ACTIVITY, NOTE, ANALYST);
        AmlCase opened = work.open(alert(), ANALYST);
        work.recordNote(opened.id(), NOTE, ANALYST);

        assertThat(protectedRows()).isGreaterThanOrEqualTo(protectedBefore + 2);
        assertThat(jdbc.sql("""
                        SELECT note FROM aml_alert_dismissal WHERE alert_id = :alert
                        UNION ALL SELECT note FROM aml_case_step WHERE case_id = :case AND note IS NOT NULL""")
                .param("alert", alert.value()).param("case", opened.id().value()).query(byte[].class).list())
                .hasSize(2).noneSatisfy(note -> assertThat(new String(note, StandardCharsets.ISO_8859_1))
                        .contains("contract"));
    }

    @Test
    void theDatabase_refusesWhatOnePersonMayNotDo() {
        AlertId sanctions = sanctionsAlert();
        AmlCase opened = work.open(sanctions, ANALYST);
        work.assign(opened.id(), COLLEAGUE);
        AmlCase pending = work.proposeClosure(opened.id(), ClosureOutcome.FALSE_POSITIVE,
                ClosureReason.NOT_THE_LISTED_PARTY, NOTE, COLLEAGUE);

        assertRefused("UPDATE aml_case SET status = 'CLOSED', version = version + 1, closed_by = opened_by, "
                + "closed_at = now() WHERE case_id = ?", opened.id().value());
        assertRefused("UPDATE aml_case SET status = 'CLOSED', version = version + 1, closed_by = 'someone', "
                + "closed_at = now(), proposed_reason = 'DATA_ERROR' WHERE case_id = ?", opened.id().value());
        assertRefused("INSERT INTO aml_case_step (step_id, case_id, number, action, actor, occurred_at, reason_code) "
                + "SELECT gen_random_uuid(), case_id, 99, 'CLOSED', opened_by, now(), 'DATA_ERROR' FROM aml_case "
                + "WHERE case_id = ?", opened.id().value());
        assertRefused("INSERT INTO aml_alert_dismissal (alert_id, reason_code, note, dismissed_by, dismissed_at, "
                + "sampled) VALUES (?, 'DATA_ERROR', '\\x00', 'someone', now(), false)", sanctionsAlertElsewhere());
        assertThat(reads.caseFile(opened.id(), VIEWER).amlCase()).isEqualTo(pending);
    }

    @Test
    void theDatabase_keepsTheRecordAsItWasMade() {
        AlertId dismissed = alert();
        dismissals.dismiss(dismissed, DismissalReason.DATA_ERROR, NOTE, ANALYST);
        AmlCase opened = work.open(alert(), ANALYST);
        UUID caseId = opened.id().value();

        assertRefused("UPDATE aml_case_step SET actor = 'someone' WHERE case_id = ?", caseId);
        assertRefused("DELETE FROM aml_case_step WHERE case_id = ?", caseId);
        assertRefused("DELETE FROM aml_case_alert WHERE case_id = ?", caseId);
        assertRefused("DELETE FROM aml_case WHERE case_id = ?", caseId);
        assertRefused("UPDATE aml_case SET account_id = gen_random_uuid(), version = 2 WHERE case_id = ?", caseId);
        assertRefused("UPDATE aml_case SET version = 3 WHERE case_id = ?", caseId);
        assertRefused("UPDATE aml_alert_dismissal SET reason_code = 'ALREADY_REVIEWED' WHERE alert_id = ?",
                dismissed.value());
        assertRefused("DELETE FROM aml_alert_dismissal WHERE alert_id = ?", dismissed.value());
        assertRefused("INSERT INTO aml_case_alert (alert_id, case_id, step_id) SELECT ?, case_id, step_id "
                + "FROM aml_case_step LIMIT 1", dismissed.value());
    }

    @Test
    void theQueue_countsWhatIsNew() {
        long before = reads.alertsWithStatus(AlertStatus.NEW, FIRST_PAGE, VIEWER).totalItems();
        AlertId waiting = alert();
        work.open(alert(), ANALYST);

        Page<TriagedAlert> queue = reads.alertsWithStatus(AlertStatus.NEW, new PageQuery(0, 1), VIEWER);

        assertThat(queue.totalItems()).isEqualTo(before + 1);
        assertThat(queue.items()).hasSize(1);
        assertThat(reads.alert(waiting, VIEWER).alert().status()).isEqualTo(AlertStatus.NEW);
        assertThat(reads.alertsWithStatus(AlertStatus.IN_CASE, FIRST_PAGE, VIEWER).totalItems()).isPositive();
    }

    /** The draw is random, so alerts are dismissed until one is in the sample: one in ten, as configured. */
    private AlertId sampledDismissal() {
        while (true) {
            AlertId alert = alert();
            if (dismissals.dismiss(alert, DismissalReason.KNOWN_COUNTERPARTY, NOTE, ANALYST).sampled()) {
                return alert;
            }
        }
    }

    private int dismissalsOnAccount() {
        return jdbc.sql("SELECT count(*) FROM aml_alert_dismissal JOIN aml_alert USING (alert_id) WHERE account_id = ?")
                .param(account.value()).query(Integer.class).single();
    }

    private AlertId alert() {
        return alert(account);
    }

    private AlertId alert(AccountId on) {
        Alert alert = alert(rulesInForce.definitionOf(StructuringParameters.RULE), on);
        assertThat(alertStore.store(new EventId(UUID.randomUUID()), alert)).isTrue();
        return alert.alertId();
    }

    private long revealed(String data, RevealReason reason) {
        return Math.round(meters.get("aml.personal.data.revealed").tags("data", data, "reason", reason.name())
                .counter().count());
    }

    private AlertId sanctionsAlert() {
        return sanctionsAlert(account);
    }

    private UUID sanctionsAlertElsewhere() {
        return sanctionsAlert(account()).value();
    }

    private AlertId sanctionsAlert(AccountId on) {
        WhitelistSubject listed = TestWhitelist.subject(on, ListEntryDigest.of(TestWhitelist.listedEntry()));
        Alert alert = alert(rulesInForce.definitionOf(SanctionsScreeningParameters.RULE), on);
        assertThat(alertStore.store(new EventId(UUID.randomUUID()), new SanctionsAlert(alert, new SanctionsMatch(
                listed.match().source(), listed.listVersion(), listed.match().entry(), Similarity.SAME)))).isTrue();
        return alert.alertId();
    }

    private Alert alert(RuleDefinition rule, AccountId on) {
        Instant now = clock.instant();
        return new Alert(new AlertId(UUID.randomUUID()), rule.reference(), rule.digest(), on,
                List.of(new EventId(UUID.randomUUID()), new EventId(UUID.randomUUID())),
                List.of(new TransferId(UUID.randomUUID())), new DetectionWindow(now, now), 1,
                TestRules.lira("98000"), TestRules.lira("50000"), rule.weight(), now);
    }

    /** The events on this test's account, each valid under its contract and without the note. */
    /** Who looked, why and at what, by ids only, and in the topic of its own (ADR-0038). */
    @Test
    void whatStaffLookAt_isPublishedWithItsReason_andNothingOfTheAnswer() {
        AlertId alert = alert();
        AmlCase opened = work.open(alert, ANALYST);
        work.assign(opened.id(), ANALYST);
        StaffId reader = new StaffId("reader-" + UUID.randomUUID());

        reads.caseFile(opened.id(), RecordedViews.investigating(reader));
        reads.alert(alert, RecordedViews.investigating(reader));
        reads.caseFile(opened.id(), new Viewer(ANALYST, false, Optional.empty()));

        List<String> seen = viewsOf(reader, 2);
        assertThat(seen).hasSize(2).allSatisfy(event -> assertThat(event).contains(
                "\"reasonCode\":\"INVESTIGATION\"", alert.toString(), opened.id().toString(), account.toString()));
        assertThat(seen.getFirst()).contains("\"resource\":\"CASE\"").doesNotContain("98000", "score");
        assertThat(viewsOf(ANALYST, 1)).filteredOn(event -> event.contains(opened.id().toString())).singleElement()
                .asString().contains("\"reasonCode\":\"ASSIGNED_CASE\"");
    }

    private List<String> viewsOf(StaffId reader, int count) {
        EventCatalog definition = EventCatalog.AML_VIEWED_V1;
        List<String> events = new TopicClient(kafka.getBootstrapServers()).readUntil(definition.topic(),
                        received -> received.stream().filter(event -> isBy(reader, event)).count() >= count).stream()
                .filter(event -> isBy(reader, event)).map(event -> TopicClient.text(event.value())).toList();
        assertThat(events).allSatisfy(event -> assertThat(contracts.validate(definition, event)).isEmpty());
        return events;
    }

    private static boolean isBy(StaffId reader, ConsumerRecord<byte[], byte[]> message) {
        return reader.value().equals(TopicClient.text(message.key()));
    }

    private List<String> published(EventCatalog definition, int count) {
        List<String> events = new TopicClient(kafka.getBootstrapServers()).readUntil(definition.topic(),
                        received -> received.stream().filter(this::isOnAccount).count() >= count).stream()
                .filter(this::isOnAccount).map(message -> TopicClient.text(message.value())).toList();
        assertThat(events).allSatisfy(event -> {
            assertThat(contracts.validate(definition, event)).isEmpty();
            assertThat(event).doesNotContain(TEXT);
        });
        return events;
    }

    private boolean isOnAccount(ConsumerRecord<byte[], byte[]> message) {
        return account.toString().equals(TopicClient.text(message.key()));
    }

    private long protectedRows() {
        return keys.rowsByKey().values().stream().mapToLong(Long::longValue).sum();
    }

    private static boolean succeeds(Runnable decision) {
        try {
            decision.run();
            return true;
        } catch (TriageRefusedException refused) {
            return false;
        }
    }

    private void assertRefused(String change, UUID id) {
        assertThatThrownBy(() -> jdbc.sql(change).param(id).update()).isInstanceOf(DataAccessException.class);
    }
}
