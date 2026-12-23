package io.github.egeozdemirr.corebank.aml.domain.party;

import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import java.util.Objects;
import java.util.Optional;

/**
 * The parties of a transfer an alert names (ADR-0030): only a {@link AlertPartyState#KEPT kept} transfer has them, and
 * they show themselves masked.
 */
public record AlertedParties(TransferId transfer, AlertPartyState state, Optional<PartyDetails> parties) {

    public AlertedParties {
        Objects.requireNonNull(transfer, "transfer");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(parties, "parties");
        if (parties.isPresent() != (state == AlertPartyState.KEPT)) {
            throw new IllegalArgumentException("a transfer has its parties exactly while they are kept");
        }
    }

    public static AlertedParties kept(TransferId transfer, PartyDetails parties) {
        return new AlertedParties(transfer, AlertPartyState.KEPT, Optional.of(parties));
    }

    public static AlertedParties without(TransferId transfer, AlertPartyState state) {
        return new AlertedParties(transfer, state, Optional.empty());
    }
}
