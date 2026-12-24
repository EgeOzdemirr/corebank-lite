package io.github.egeozdemirr.corebank.aml.application;

import static io.github.egeozdemirr.corebank.aml.support.TestWhitelist.NOTE;
import static io.github.egeozdemirr.corebank.aml.support.TestWhitelist.PROPOSED_AT;
import static io.github.egeozdemirr.corebank.aml.support.TestWhitelist.VALIDITY_DAYS;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.application.RestateWhitelistService.Outcome;
import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntry;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntryId;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistSubject;
import io.github.egeozdemirr.corebank.aml.support.InMemoryWhitelist;
import io.github.egeozdemirr.corebank.aml.support.MutableClock;
import io.github.egeozdemirr.corebank.aml.support.TestWhitelist;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The whitelist topic follows the database (ADR-0031), whatever the topic lost or still says. */
class RestateWhitelistServiceTest {

    private static final Instant APPROVED_AT = PROPOSED_AT.plus(Duration.ofHours(1));
    private static final Instant REVOKED_AT = APPROVED_AT.plus(Duration.ofHours(1));
    private static final Instant NOW = REVOKED_AT.plus(Duration.ofHours(1));

    private final MutableClock clock = new MutableClock(NOW);
    private final InMemoryWhitelist whitelist = new InMemoryWhitelist();
    private final RestateWhitelistService restatement = new RestateWhitelistService(whitelist, whitelist, clock);

    @Test
    void anApprovalInForceThatWasNotPublished_isAnnouncedAgain() {
        WhitelistEntry known = stored(approved(TestWhitelist.subject()));
        WhitelistEntry lost = stored(approved(TestWhitelist.subject()));

        assertThat(restate(Set.of(known.id()))).isEqualTo(new Outcome(1, 0, 0));
        assertThat(whitelist.restatements()).containsExactly(lost);
    }

    @Test
    void whatCoversNothingNow_isNotMissed() {
        stored(TestWhitelist.proposed());
        stored(TestWhitelist.proposed().reject(TestWhitelist.bySupervisor(APPROVED_AT)));
        stored(revoked(approved(TestWhitelist.subject())));
        WhitelistEntry runOut = stored(approved(TestWhitelist.subject()));
        clock.advance(Duration.ofDays(VALIDITY_DAYS));

        assertThat(restate(Set.of())).isEqualTo(new Outcome(0, 0, 0));
        assertThat(restate(Set.of(runOut.id()))).as("an approval that ran out is published rightly")
                .isEqualTo(new Outcome(0, 0, 0));
        assertThat(whitelist.restatements()).isEmpty();
    }

    @Test
    void anApprovalStillPublishedAfterItsRevocation_isAnnouncedAsRevoked() {
        WhitelistEntry revoked = stored(revoked(approved(TestWhitelist.subject())));

        Outcome outcome = restate(Set.of(revoked.id()));

        assertThat(outcome).isEqualTo(new Outcome(0, 1, 0));
        assertThat(outcome.unfounded()).isEqualTo(1);
        assertThat(whitelist.restatements()).containsExactly(revoked);
    }

    @Test
    void aMatchApprovedAnewAfterARevocation_isLastAnnouncedAsApproved() {
        WhitelistSubject subject = TestWhitelist.subject();
        WhitelistEntry revoked = stored(revoked(approved(subject)));
        WhitelistEntry current = stored(TestWhitelist.proposed(subject)
                .approve(TestWhitelist.bySupervisor(REVOKED_AT.plusSeconds(1))));

        assertThat(restate(Set.of(revoked.id()))).isEqualTo(new Outcome(1, 1, 0));
        assertThat(whitelist.restatements()).containsExactly(revoked, current);
    }

    @Test
    void aPublishedApprovalTheDatabaseDoesNotHold_isCountedOnly() {
        Outcome outcome = restate(Set.of(new WhitelistEntryId(UUID.randomUUID())));

        assertThat(outcome).isEqualTo(new Outcome(0, 0, 1));
        assertThat(outcome.unfounded()).isEqualTo(1);
        assertThat(whitelist.restatements()).isEmpty();
    }

    @Test
    void aDecisionJustMade_isLeftToItsOwnAnnouncement() {
        stored(approved(TestWhitelist.subject()));
        WhitelistEntry revoked = stored(revoked(approved(TestWhitelist.subject())));

        assertThat(restatement.restate(Set.of(revoked.id()), APPROVED_AT)).isEqualTo(new Outcome(0, 0, 0));
        assertThat(whitelist.restatements()).isEmpty();
    }

    private Outcome restate(Set<WhitelistEntryId> published) {
        return restatement.restate(published, clock.instant());
    }

    private WhitelistEntry stored(WhitelistEntry entry) {
        whitelist.add(entry, JustificationNote.of(NOTE));
        return entry;
    }

    private static WhitelistEntry approved(WhitelistSubject subject) {
        return TestWhitelist.proposed(subject).approve(TestWhitelist.bySupervisor(APPROVED_AT));
    }

    private static WhitelistEntry revoked(WhitelistEntry approved) {
        return approved.revoke(TestWhitelist.bySupervisor(REVOKED_AT));
    }
}
