package io.github.egeozdemirr.corebank.aml.infrastructure.alertstore;

import static io.github.egeozdemirr.corebank.aml.infrastructure.alertstore.AlertFields.object;
import static io.github.egeozdemirr.corebank.aml.infrastructure.alertstore.AlertFields.text;
import static io.github.egeozdemirr.corebank.aml.infrastructure.alertstore.AlertFields.uuid;
import static io.github.egeozdemirr.corebank.aml.infrastructure.alertstore.AlertFields.value;

import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.domain.alert.InvalidAlertException;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListEntryId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsAlert;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListVersionId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsMatch;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsSource;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.Similarity;
import java.math.BigDecimal;
import java.util.Optional;
import tools.jackson.databind.JsonNode;

/**
 * Reads the listed entry an R05 alert matched (ADR-0031): none when the field is absent or null, as on every other
 * rule's alert. The grouping key must be the one of the alert's account and entry, or cases would collect the wrong
 * alerts.
 */
final class SanctionsMatchReader {

    private static final String SANCTIONS_MATCH = "sanctionsMatch";
    private static final String GROUPING_KEY = "groupingKey";

    private SanctionsMatchReader() {
    }

    static Optional<SanctionsMatch> read(JsonNode payload, Alert alert) {
        if (!payload.has(SANCTIONS_MATCH) || payload.get(SANCTIONS_MATCH).isNull()) {
            return Optional.empty();
        }
        JsonNode match = object(payload, SANCTIONS_MATCH);
        SanctionsMatch sanctionsMatch = new SanctionsMatch(value(match, "listSource", SanctionsSource::valueOf),
                new SanctionsListVersionId(uuid(match, "listVersionId")),
                value(match, "listEntryId", ListEntryId::new),
                value(match, "similarity", similarity -> new Similarity(new BigDecimal(similarity))));
        String groupingKey = new SanctionsAlert(alert, sanctionsMatch).groupingKey().toString();
        if (!groupingKey.equals(text(match, GROUPING_KEY))) {
            throw new InvalidAlertException(GROUPING_KEY + " is not the one of the alert's account and entry");
        }
        return Optional.of(sanctionsMatch);
    }
}
