package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.domain.party.AlertPartyState;
import io.github.egeozdemirr.corebank.aml.domain.party.AlertedParties;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyDetails;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Who a transfer was between: null values unless the parties are kept. */
public record TransferPartiesResponse(UUID transferId, AlertPartyState state, @Nullable String sourceIban,
                                      @Nullable String targetIban, @Nullable String beneficiaryName) {

    /** As every view shows them (ADR-0021): the last digits of an IBAN and the first letters of a name. */
    static TransferPartiesResponse masked(AlertedParties alerted) {
        return new TransferPartiesResponse(alerted.transfer().value(), alerted.state(),
                alerted.parties().map(parties -> parties.sourceIban().masked()).orElse(null),
                alerted.parties().map(parties -> parties.targetIban().masked()).orElse(null),
                alerted.parties().map(parties -> parties.beneficiaryName().masked()).orElse(null));
    }

    /** In full, only as the answer to a recorded opening. */
    static TransferPartiesResponse opened(UUID transferId, PartyDetails parties) {
        return new TransferPartiesResponse(transferId, AlertPartyState.KEPT,
                parties.sourceIban().value(), parties.targetIban().value(), parties.beneficiaryName().value());
    }
}
