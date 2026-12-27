package io.github.egeozdemirr.corebank.aml.application;

import static io.github.egeozdemirr.corebank.aml.support.TestWhitelist.ANALYST;
import static io.github.egeozdemirr.corebank.aml.support.TestWhitelist.NOTE;
import static io.github.egeozdemirr.corebank.aml.support.TestWhitelist.PROPOSED_AT;
import static io.github.egeozdemirr.corebank.aml.support.TestWhitelist.SUPERVISOR;
import static io.github.egeozdemirr.corebank.aml.support.TestWhitelist.VALIDITY_DAYS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.casework.NoteSubject;
import io.github.egeozdemirr.corebank.aml.domain.casework.PartyNameRefusal;
import io.github.egeozdemirr.corebank.aml.domain.exception.DomainException;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyName;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListEntryDigest;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListedEntries;
import io.github.egeozdemirr.corebank.aml.domain.staff.ActorId;
import io.github.egeozdemirr.corebank.aml.domain.staff.DataReader;
import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import io.github.egeozdemirr.corebank.aml.domain.staff.RevealReason;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import io.github.egeozdemirr.corebank.aml.domain.viewing.Viewer;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntry;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntryId;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistReason;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistRules;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistStatus;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistSubject;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistValidity;
import io.github.egeozdemirr.corebank.aml.infrastructure.sanctions.ShippedLists;
import io.github.egeozdemirr.corebank.aml.support.ConfiguredNameMatching;
import io.github.egeozdemirr.corebank.aml.support.InMemoryWhitelist;
import io.github.egeozdemirr.corebank.aml.support.MutableClock;
import io.github.egeozdemirr.corebank.aml.support.RecordedViews;
import io.github.egeozdemirr.corebank.aml.support.TestWhitelist;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

/** The whitelist's use cases (ADR-0031): every change and every opened note is announced. */
class WhitelistServicesTest {

    private static final Duration NOTE_RETENTION = Duration.ofDays(30);
    private static final int BATCH = 10;
    private static final DataReader OVERSEER = new DataReader(SUPERVISOR, true);
    private static final Viewer VIEWER = RecordedViews.investigating(SUPERVISOR);

    private final MutableClock clock = new MutableClock(PROPOSED_AT);
    private final InMemoryWhitelist whitelist = new InMemoryWhitelist();
    private final ListedEntries inForce = new ListedEntries(ShippedLists.inForce());
    private final ListedEntries withoutLists = new ListedEntries(List.of());
    private final WhitelistRules rules = new WhitelistRules(new WhitelistValidity(VALIDITY_DAYS), NOTE_RETENTION);
    private final List<PartyNameRefusal> refusals = new ArrayList<>();
    private final ProposeWhitelistEntryService proposals = new ProposeWhitelistEntryService(whitelist, whitelist,
            new RecordWhitelistProposalService(whitelist, 
                    ConfiguredNameMatching.noteCheck(whitelist, refusals::add), whitelist),
            inForce, rules, clock);
    private final DecideWhitelistEntryService decisions = new DecideWhitelistEntryService(whitelist, whitelist,
            inForce, clock);
    private final RevealWhitelistNoteService notes = new RevealWhitelistNoteService(whitelist, whitelist, whitelist,
            clock);
    private final EraseWhitelistNotesService erasure = new EraseWhitelistNotesService(whitelist, rules, clock);
    private final ReadWhitelistService reads = new ReadWhitelistService(whitelist,
            new RecordedViews().recordedAt(clock));

    @Test
    void aProposal_isAboutTheAlertsMatch_andIsAnnounced() {
        WhitelistSubject subject = TestWhitelist.subject();

        WhitelistEntry proposed = propose(whitelist.alertOn(subject), VALIDITY_DAYS);

        assertThat(proposed.subject()).isEqualTo(subject);
        assertThat(reads.entry(proposed.id(), VIEWER)).isEqualTo(proposed);
        assertThat(whitelist.changes()).containsExactly(proposed);
    }

    @Test
    void anUnknownAlert_aValidityTooLong_andAChangedListedEntry_areRefused() {
        AlertId alert = whitelist.alertOn(TestWhitelist.subject());
        AlertId outdated = whitelist.alertOn(TestWhitelist.subject(TestWhitelist.subject().match().account(),
                new ListEntryDigest("0".repeat(64))));

        assertRefused("SANCTIONS_ALERT_NOT_FOUND", () -> propose(new AlertId(UUID.randomUUID()), VALIDITY_DAYS));
        assertRefused("WHITELIST_VALIDITY_TOO_LONG", () -> propose(alert, VALIDITY_DAYS + 1));
        assertRefused("LISTED_ENTRY_CHANGED", () -> propose(outdated, VALIDITY_DAYS));
        assertThat(whitelist.changes()).isEmpty();
    }

    @Test
    void aMatchHasOneOpenEntryAtATime_andANewOneOnceThatHasEnded() {
        AlertId alert = whitelist.alertOn(TestWhitelist.subject());
        WhitelistEntry first = propose(alert, VALIDITY_DAYS);
        assertRefused("WHITELIST_ENTRY_ALREADY_OPEN", () -> propose(alert, VALIDITY_DAYS));

        decisions.approve(first.id(), SUPERVISOR);
        assertRefused("WHITELIST_ENTRY_ALREADY_OPEN", () -> propose(alert, VALIDITY_DAYS));

        clock.advance(Duration.ofDays(VALIDITY_DAYS));
        assertThat(propose(alert, VALIDITY_DAYS).status()).isEqualTo(WhitelistStatus.PROPOSED);
    }

    @Test
    void everyDecision_isStoredAndAnnounced() {
        WhitelistEntry rejected = decisions.reject(propose().id(), SUPERVISOR);
        WhitelistEntry approved = decisions.approve(propose().id(), SUPERVISOR);
        WhitelistEntry revoked = decisions.revoke(approved.id(), SUPERVISOR);

        assertThat(reads.entry(rejected.id(), VIEWER).status()).isEqualTo(WhitelistStatus.REJECTED);
        assertThat(reads.entry(revoked.id(), VIEWER).status()).isEqualTo(WhitelistStatus.REVOKED);
        assertThat(whitelist.changes()).extracting(WhitelistEntry::status).containsExactly(WhitelistStatus.PROPOSED,
                WhitelistStatus.REJECTED, WhitelistStatus.PROPOSED, WhitelistStatus.APPROVED, WhitelistStatus.REVOKED);
        assertThat(reads.withStatus(WhitelistStatus.REVOKED, new PageQuery(0, BATCH), VIEWER).entries())
                .containsExactly(revoked);
        assertThat(reads.withStatus(WhitelistStatus.PROPOSED, new PageQuery(0, BATCH), VIEWER).totalEntries()).isZero();
    }

    @Test
    void aRefusedDecision_changesAndAnnouncesNothing() {
        WhitelistEntry proposed = propose();
        DecideWhitelistEntryService afterAListChange = new DecideWhitelistEntryService(whitelist, whitelist,
                withoutLists, clock);

        assertRefused("WHITELIST_SELF_DECISION", () -> decisions.approve(proposed.id(), ANALYST));
        assertRefused("LISTED_ENTRY_CHANGED", () -> afterAListChange.approve(proposed.id(), SUPERVISOR));
        assertRefused("WHITELIST_ENTRY_NOT_IN_FORCE", () -> decisions.revoke(proposed.id(), SUPERVISOR));
        assertRefused("WHITELIST_ENTRY_NOT_FOUND",
                () -> decisions.approve(new WhitelistEntryId(UUID.randomUUID()), SUPERVISOR));
        assertThat(whitelist.changes()).containsExactly(proposed);
        assertThat(reads.entry(proposed.id(), VIEWER)).isEqualTo(proposed);
    }

    @Test
    void openingANote_isAnnouncedWithItsReaderAndReason() {
        WhitelistEntry proposed = propose();

        assertThat(notes.reveal(proposed.id(), RevealReason.DECISION_REVIEW, OVERSEER).value()).isEqualTo(NOTE);

        assertThat(whitelist.reveals()).singleElement().satisfies(reveal -> {
            assertThat(reveal.entry()).isEqualTo(proposed.id());
            assertThat(reveal.match()).isEqualTo(proposed.subject().match());
            assertThat(reveal.reason()).isEqualTo(RevealReason.DECISION_REVIEW);
            assertThat(reveal.opened().by()).isEqualTo(SUPERVISOR);
        });
    }

    @Test
    void anAuditor_opensANoteForAnAuditSampleOnly() {
        WhitelistEntry proposed = propose();
        DataReader auditor = DataReader.auditor(new StaffId("auditor-1"));

        for (RevealReason notTheirs : List.of(RevealReason.DECISION_REVIEW, RevealReason.INVESTIGATION)) {
            assertRefused("AUDIT_REASON_REQUIRED", () -> notes.reveal(proposed.id(), notTheirs, auditor));
        }
        assertThat(whitelist.reveals()).isEmpty();
        assertThat(notes.reveal(proposed.id(), RevealReason.AUDIT_SAMPLING, auditor).value()).isEqualTo(NOTE);
    }

    @Test
    void aNoteThatNamesTheAlertsParty_isRefused_andNothingIsProposed() {
        WhitelistSubject matched = TestWhitelist.subject();
        AlertId alert = whitelist.alertOn(matched);
        whitelist.nameParty(alert, new PartyName("Passport Shows"));

        assertRefused("NOTE_NAMES_PARTY", () -> propose(alert, VALIDITY_DAYS));

        assertThat(whitelist.changes()).isEmpty();
        assertThat(refusals).singleElement().satisfies(refusal -> {
            assertThat(refusal.writer()).isEqualTo(ActorId.of(ANALYST));
            assertThat(refusal.subject()).isEqualTo(new NoteSubject.OfAlert(alert,
                    matched.match().account()));
        });
    }

    @Test
    void aNote_isErasedItsRetentionAfterTheEntryEnded_andTheDecisionStays() {
        WhitelistEntry waiting = propose();
        WhitelistEntry approved = decisions.approve(propose().id(), SUPERVISOR);
        clock.advance(Duration.ofDays(VALIDITY_DAYS).plus(NOTE_RETENTION).minusSeconds(1));
        assertThat(erasure.eraseDue(BATCH)).isZero();

        clock.advance(Duration.ofSeconds(1));

        assertThat(erasure.eraseDue(BATCH)).isOne();
        assertRefused("WHITELIST_NOTE_ERASED",
                () -> notes.reveal(approved.id(), RevealReason.AUDIT_SAMPLING, OVERSEER));
        assertThat(whitelist.reveals()).isEmpty();
        assertThat(reads.entry(approved.id(), VIEWER)).isEqualTo(approved);
        assertThat(whitelist.findNote(waiting.id())).isPresent();
    }

    private WhitelistEntry propose() {
        return propose(whitelist.alertOn(TestWhitelist.subject()), VALIDITY_DAYS);
    }

    private WhitelistEntry propose(AlertId alert, int validityDays) {
        return proposals.propose(new ProposeWhitelistEntryCommand(alert, WhitelistReason.DIFFERENT_BIRTH_DATE,
                JustificationNote.of(NOTE), new WhitelistValidity(validityDays), ANALYST));
    }

    private static void assertRefused(String errorCode, ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(DomainException.class,
                refused -> assertThat(refused.errorCode()).isEqualTo(errorCode));
    }
}
