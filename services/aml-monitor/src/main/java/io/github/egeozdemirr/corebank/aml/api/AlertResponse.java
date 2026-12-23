package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriagedAlert;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.party.AlertedParties;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsMatch;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * An alert with what explains it (ADR-0028): the rule version and the digest of its parameters, the events and
 * transfers that triggered it, the facts the rule computed and, for a sanctions alert, the listed entry. The parties
 * are masked; in full they stay behind a recorded opening (ADR-0030).
 */
public record AlertResponse(AlertSummaryResponse summary, String parameterDigest, Instant windowFrom,
                            Instant windowUntil, MoneyResponse thresholdAmount, List<UUID> triggeringEventIds,
                            List<UUID> transferIds, List<TransferPartiesResponse> parties,
                            @Nullable SanctionsMatchResponse sanctionsMatch,
                            @Nullable DismissalResponse dismissal) {

    public AlertResponse {
        triggeringEventIds = List.copyOf(triggeringEventIds);
        transferIds = List.copyOf(transferIds);
        parties = List.copyOf(parties);
    }

    static AlertResponse from(TriagedAlert triaged, List<AlertedParties> parties) {
        Alert alert = triaged.alert();
        return new AlertResponse(AlertSummaryResponse.from(triaged), alert.parameterDigest().hex(),
                alert.window().from(), alert.window().until(), MoneyResponse.from(alert.thresholdAmount()),
                alert.triggeringEvents().stream().map(EventId::value).toList(),
                alert.transfers().stream().map(TransferId::value).toList(),
                parties.stream().map(TransferPartiesResponse::masked).toList(),
                triaged.match().map(SanctionsMatchResponse::from).orElse(null),
                triaged.dismissal().map(DismissalResponse::from).orElse(null));
    }

    /** The listed entry a name matched, by its list's own id, and how alike the names are. */
    public record SanctionsMatchResponse(String listSource, String listEntryId, UUID listVersionId,
                                         BigDecimal similarity) {

        static SanctionsMatchResponse from(SanctionsMatch match) {
            return new SanctionsMatchResponse(match.source().name(), match.entry().value(),
                    match.listVersion().value(), match.similarity().value());
        }
    }
}
