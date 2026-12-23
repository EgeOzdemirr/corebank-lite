package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.AccountHolder;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.HolderRescreening;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Screens account holders again with the lists and R05's version in force (ADR-0031, K7), a batch per transaction: the
 * alerts and the mark that the holders were screened are stored together or not at all, so a run that stops part of the
 * way goes on where it stopped and raises nothing twice.
 */
@Service
public class RescreenHoldersService {

    private final AccountHolders holders;
    private final AlertedEntries alertedEntries;
    private final RescreeningAlerts alerts;
    private final HolderRescreening rescreening;
    private final Clock clock;

    public RescreenHoldersService(AccountHolders holders, AlertedEntries alertedEntries, RescreeningAlerts alerts,
                                  HolderRescreening rescreening, Clock clock) {
        this.holders = holders;
        this.alertedEntries = alertedEntries;
        this.alerts = alerts;
        this.rescreening = rescreening;
        this.clock = clock;
    }

    /**
     * @param recordedBefore leaves out holders stored so recently that detection's own alert on their opening may not
     *                       be stored yet
     */
    @Transactional
    public Batch rescreen(Instant recordedBefore, int limit) {
        Instant now = clock.instant();
        List<AccountHolder> batch = holders.notScreenedWith(rescreening.basis(), recordedBefore, limit);
        int raised = 0;
        int known = 0;
        for (AccountHolder holder : batch) {
            HolderRescreening.Result result = rescreening.screen(holder, alertedEntries::digestsOf, now);
            result.newMatches().forEach(alerts::raise);
            raised += result.newMatches().size();
            known += result.knownMatches();
        }
        holders.markScreened(batch, rescreening.basis(), now);
        return new Batch(batch.size(), raised, known);
    }

    /** What a batch did: holders screened, matches alerted on, and matches that had their alert already. */
    public record Batch(int holders, int raised, int known) {

        public static final Batch NONE = new Batch(0, 0, 0);

        public Batch plus(Batch other) {
            return new Batch(holders + other.holders, raised + other.raised, known + other.known);
        }
    }
}
