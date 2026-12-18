package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyHold;
import io.github.egeozdemirr.corebank.aml.domain.party.TransferParties;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The hold's three steps (ADR-0030), each a transaction of its own and run in this order by one job: keep the held
 * parties of transfers alerts name, mark those that can no longer come, then release everything older than the hold.
 * Detection and the holding consumer run apart, so an alert may be stored before or after its transfers' parties are
 * held; copying in a job after both have committed needs no order between them.
 */
@Service
public class KeepAlertPartiesService {

    private final HeldParties heldParties;
    private final AlertParties alertParties;
    private final PartyHold hold;
    private final Clock clock;

    public KeepAlertPartiesService(HeldParties heldParties, AlertParties alertParties, PartyHold hold, Clock clock) {
        this.heldParties = heldParties;
        this.alertParties = alertParties;
        this.hold = hold;
        this.clock = clock;
    }

    /** @return how many transfers' parties were kept */
    @Transactional
    public int keepAlerted(int batchSize) {
        List<TransferParties> alerted = heldParties.ofAlertedTransfersNotKept(batchSize);
        Instant now = clock.instant();
        alerted.forEach(parties -> alertParties.keep(parties, now));
        return alerted.size();
    }

    /** @return the transfers whose parties were marked unavailable */
    @Transactional
    public List<TransferId> markUnavailable(int batchSize) {
        Instant now = clock.instant();
        List<TransferId> missing = alertParties.alertedWithoutParties(now.minus(hold.hold()), batchSize);
        missing.forEach(transfer -> alertParties.markUnavailable(transfer, now));
        return missing;
    }

    /** @return how many transfers' parties were released */
    @Transactional
    public int releaseExpired(int batchSize) {
        return heldParties.releaseRecordedBefore(holdStart(), batchSize);
    }

    /** How many held parties are older than the hold: zero while the job keeps up. */
    public long countOverdue() {
        return heldParties.countRecordedBefore(holdStart());
    }

    private Instant holdStart() {
        return clock.instant().minus(hold.hold());
    }
}
