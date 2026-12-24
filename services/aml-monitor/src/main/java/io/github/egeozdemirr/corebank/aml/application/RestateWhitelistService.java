package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntry;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntryId;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistStatus;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Announces whitelist entries again whose published state is not the database's (ADR-0031): an approval in force that
 * detection does not know, whose match would raise its alerts again, and an approval detection still knows although it
 * was revoked, which would keep them back. Each entry is locked and announced as it is then, so a decision made
 * meanwhile is never overwritten by an older state.
 */
@Service
public class RestateWhitelistService {

    private final WhitelistEntries entries;
    private final WhitelistEvents events;
    private final Clock clock;

    public RestateWhitelistService(WhitelistEntries entries, WhitelistEvents events, Clock clock) {
        this.entries = entries;
        this.events = events;
        this.clock = clock;
    }

    /**
     * @param published     the approvals detection reads
     * @param changedBefore entries changed since are left out: their own announcement may still be on its way
     */
    @Transactional
    public Outcome restate(Set<WhitelistEntryId> published, Instant changedBefore) {
        List<WhitelistEntry> inForce = entries.inForce(clock.instant());
        List<WhitelistEntryId> missing = inForce.stream()
                .filter(entry -> isSettled(entry, changedBefore))
                .map(WhitelistEntry::id).filter(id -> !published.contains(id)).toList();
        List<WhitelistEntryId> revoked = new ArrayList<>();
        int unknown = 0;
        for (WhitelistEntryId id : withoutThoseInForce(published, inForce)) {
            Optional<WhitelistEntry> recorded = entries.find(id);
            if (recorded.isEmpty()) {
                unknown++;
            } else if (recorded.filter(entry -> isWithdrawn(entry, changedBefore)).isPresent()) {
                revoked.add(id);
            }
        }
        // The revoked first: a match may have been approved anew since, and its latest announcement must be that one.
        revoked.forEach(this::announce);
        missing.forEach(this::announce);
        return new Outcome(missing.size(), revoked.size(), unknown);
    }

    private static List<WhitelistEntryId> withoutThoseInForce(Set<WhitelistEntryId> published,
                                                              List<WhitelistEntry> inForce) {
        Set<WhitelistEntryId> remaining = new HashSet<>(published);
        inForce.stream().map(WhitelistEntry::id).forEach(remaining::remove);
        return List.copyOf(remaining);
    }

    /** An approval that has only run out is announced rightly: it covers what occurred while it applied. */
    private static boolean isWithdrawn(WhitelistEntry entry, Instant changedBefore) {
        return entry.status() != WhitelistStatus.APPROVED && isSettled(entry, changedBefore);
    }

    private static boolean isSettled(WhitelistEntry entry, Instant changedBefore) {
        return entry.latestAction().at().isBefore(changedBefore);
    }

    private void announce(WhitelistEntryId id) {
        entries.findForChange(id).ifPresent(entry -> events.restated(entry, clock.instant()));
    }

    /**
     * What a comparison found.
     *
     * @param missing approvals in force that were not published, announced again
     * @param revoked approvals still published although they were revoked, announced as they are
     * @param unknown approvals published that the database does not hold, which nothing here can put right
     */
    public record Outcome(int missing, int revoked, int unknown) {

        /** Published approvals that no decision in the database supports. */
        public int unfounded() {
            return revoked + unknown;
        }
    }
}
