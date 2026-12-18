package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.party.TransferParties;
import java.time.Instant;
import java.util.List;

/**
 * The parties of every posted transfer, held encrypted for a short time so that those an alert names can be kept
 * (ADR-0030). Found only by transfer id; their IBANs are searchable only by keyed hash.
 */
public interface HeldParties {

    /** @return whether the parties were new; false when the transfer's parties are held already */
    boolean hold(TransferParties parties, Instant recordedAt);

    /** Held parties of transfers some alert names, whose parties are not kept yet; the oldest first. */
    List<TransferParties> ofAlertedTransfersNotKept(int limit);

    /** Releases (deletes) parties recorded before the cutoff, whether an alert named them or not. */
    int releaseRecordedBefore(Instant cutoff, int limit);

    /** How many parties recorded before the cutoff are still held. */
    long countRecordedBefore(Instant cutoff);
}
