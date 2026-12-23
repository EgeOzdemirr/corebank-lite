package io.github.egeozdemirr.corebank.aml.application;

import static io.github.egeozdemirr.corebank.aml.support.TestCasework.ANALYST;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.NOTE;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.NOW;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.PARTIES;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.SUPERVISOR;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.account;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.alertOn;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.by;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.keptPartiesOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseRefusedException;
import io.github.egeozdemirr.corebank.aml.domain.casework.DataReveal;
import io.github.egeozdemirr.corebank.aml.domain.casework.DismissalReason;
import io.github.egeozdemirr.corebank.aml.domain.casework.RevealSubject;
import io.github.egeozdemirr.corebank.aml.domain.casework.StepNote;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriageRefusedException;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriagedAlert;
import io.github.egeozdemirr.corebank.aml.domain.party.AlertPartyState;
import io.github.egeozdemirr.corebank.aml.domain.party.AlertedParties;
import io.github.egeozdemirr.corebank.aml.domain.staff.AuditReasonRequiredException;
import io.github.egeozdemirr.corebank.aml.domain.staff.DataReader;
import io.github.egeozdemirr.corebank.aml.domain.staff.RevealReason;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import io.github.egeozdemirr.corebank.aml.support.ConfiguredNameMatching;
import io.github.egeozdemirr.corebank.aml.support.InMemoryCasework;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Who may open a case's parties and notes, and that every opening is announced (ADR-0030, ADR-0032). */
class RevealCaseDataServiceTest {

    private static final DataReader OVERSEER = new DataReader(SUPERVISOR, true);
    private static final DataReader ASSIGNED = new DataReader(ANALYST, false);

    private final InMemoryCasework casework = new InMemoryCasework();
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final CaseAlerts joining = new CaseAlerts(casework, casework);
    private final RecordCaseStepService steps = new RecordCaseStepService(casework,
            ConfiguredNameMatching.noteCheck(casework), casework);
    private final WorkCaseService work = new WorkCaseService(joining, casework, steps, clock);
    private final RevealCaseDataService reveals = new RevealCaseDataService(casework, casework, casework, casework,
            casework, clock);
    private final TriagedAlert alert = alertOn(account());
    private final TransferId transfer = alert.alert().transfers().getFirst();

    @Test
    void theAssignedAnalyst_opensAKeptTransfersParties() {
        CaseId examined = assignedCase();
        casework.keepParties(keptPartiesOf(alert));

        assertThat(reveals.revealParties(examined, transfer, RevealReason.INVESTIGATION, ASSIGNED)).isEqualTo(PARTIES);

        assertThat(casework.reveals()).containsExactly(new DataReveal(alert.alert().accountId(),
                new RevealSubject.CaseTransferParties(examined, transfer), RevealReason.INVESTIGATION, by(ANALYST)));
    }

    /** Taking a case on is what makes its data an analyst's business; having opened it is not enough. */
    @Test
    void anAnalystWithoutTheCase_opensNothing_andNothingIsAnnounced() {
        CaseId examined = work.open(casework.store(alert), ANALYST).id();
        casework.keepParties(keptPartiesOf(alert));

        assertThatThrownBy(() -> reveals.revealParties(examined, transfer, RevealReason.INVESTIGATION, ASSIGNED))
                .isInstanceOf(CaseRefusedException.class);
        assertThatThrownBy(() -> reveals.revealCaseNotes(examined, RevealReason.INVESTIGATION, ASSIGNED))
                .isInstanceOf(CaseRefusedException.class);
        assertThat(casework.reveals()).isEmpty();
    }

    @Test
    void aTransferTheCaseDoesNotExamine_orWithoutParties_isRefused() {
        CaseId examined = assignedCase();
        TriagedAlert elsewhere = alertOn(account());
        casework.store(elsewhere);
        casework.keepParties(keptPartiesOf(elsewhere));

        assertThatThrownBy(() -> reveals.revealParties(examined, elsewhere.alert().transfers().getFirst(),
                RevealReason.INVESTIGATION, OVERSEER)).hasMessageContaining("No alert of the case");
        assertThatThrownBy(() -> reveals.revealParties(examined, transfer, RevealReason.INVESTIGATION, OVERSEER))
                .hasMessageContaining("PENDING");
        casework.keepParties(AlertedParties.without(transfer, AlertPartyState.ERASED));
        assertThatThrownBy(() -> reveals.revealParties(examined, transfer, RevealReason.INVESTIGATION, OVERSEER))
                .hasMessageContaining("ERASED");
        assertThat(casework.reveals()).isEmpty();
    }

    @Test
    void whoOverseesCases_opensTheNotesAsTheyStand() {
        CaseId examined = assignedCase();
        AmlCase noted = work.recordNote(examined, NOTE, ANALYST);

        assertThat(reveals.revealCaseNotes(examined, RevealReason.DECISION_REVIEW, OVERSEER))
                .containsExactly(new StepNote(noted.version(), NOTE));

        assertThat(casework.reveals()).singleElement().extracting(DataReveal::subject)
                .isEqualTo(new RevealSubject.CaseNotes(examined, noted.version()));
    }

    /** One rule for every way to a note; the evidence pack's key follows it too (EvidenceKeyServicesTest). */
    @Test
    void anAuditor_opensNotesForAnAuditSampleOnly() {
        CaseId examined = assignedCase();
        AmlCase noted = work.recordNote(examined, NOTE, ANALYST);
        TriagedAlert dismissed = alertOn(account());
        casework.store(dismissed);
        casework.add(dismissed.dismiss(DismissalReason.DATA_ERROR, by(ANALYST), false), NOTE);
        DataReader auditor = DataReader.auditor(new StaffId("auditor-1"));

        for (RevealReason notTheirs : List.of(RevealReason.DECISION_REVIEW, RevealReason.INVESTIGATION)) {
            assertThatThrownBy(() -> reveals.revealCaseNotes(examined, notTheirs, auditor))
                    .isInstanceOf(AuditReasonRequiredException.class);
            assertThatThrownBy(() -> reveals.revealDismissalNote(dismissed.id(), notTheirs, auditor))
                    .isInstanceOf(AuditReasonRequiredException.class);
        }
        assertThat(casework.reveals()).isEmpty();

        assertThat(reveals.revealCaseNotes(examined, RevealReason.AUDIT_SAMPLING, auditor))
                .containsExactly(new StepNote(noted.version(), NOTE));
        assertThat(reveals.revealDismissalNote(dismissed.id(), RevealReason.AUDIT_SAMPLING, auditor)).isEqualTo(NOTE);
        assertThat(casework.reveals()).hasSize(2);
    }

    @Test
    void anAlertThatWasNotDismissed_hasNoNoteToOpen() {
        casework.store(alert);

        assertThatThrownBy(() -> reveals.revealDismissalNote(alert.id(), RevealReason.AUDIT_SAMPLING, OVERSEER))
                .isInstanceOf(TriageRefusedException.class);
        assertThat(casework.reveals()).isEmpty();
    }

    private CaseId assignedCase() {
        CaseId opened = work.open(casework.store(alert), ANALYST).id();
        work.assign(opened, ANALYST);
        return opened;
    }
}
