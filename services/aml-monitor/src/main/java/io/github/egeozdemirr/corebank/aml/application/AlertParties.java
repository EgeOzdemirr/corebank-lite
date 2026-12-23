package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.domain.casework.PartyRetention;
import io.github.egeozdemirr.corebank.aml.domain.party.TransferParties;
import java.time.Instant;
import java.util.List;

/**
 * The parties of the transfers alerts name, kept encrypted until the retention period of the case ends (ADR-0030).
 * Rows are never deleted: the case record outlives the personal data, which is erased in place.
 */
public interface AlertParties {

    /** Keeps the parties; a transfer whose parties were marked unavailable gets them now. */
    void keep(TransferParties parties, Instant keptAt);

    /**
     * Transfers named by alerts recorded before the given time whose parties are neither kept, marked nor held: they
     * can no longer come.
     */
    List<TransferId> alertedWithoutParties(Instant alertsRecordedBefore, int limit);

    void markUnavailable(TransferId transfer, Instant markedAt);

    /**
     * Sets when kept parties are erased, for transfers whose alerts are all decided: the latest of the times the
     * decisions give. A time already set only moves later.
     */
    int scheduleErasure(PartyRetention retention);

    /**
     * Erases the kept parties whose erase-after time has come, unless an alert on the transfer is undecided again; the
     * rows stay, marked erased.
     */
    int eraseDue(Instant now, int limit);
}
