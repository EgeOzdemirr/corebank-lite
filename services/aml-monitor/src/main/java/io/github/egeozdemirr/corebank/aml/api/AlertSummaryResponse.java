package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.domain.casework.AlertStatus;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriagedAlert;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** An alert in a list: its rule, its account and where it stands. */
public record AlertSummaryResponse(UUID alertId, AlertStatus status, String ruleId, int ruleVersion, UUID accountId,
                                   BigDecimal score, int transferCount, MoneyResponse totalAmount,
                                   Instant detectedAt, @Nullable UUID caseId) {

    static AlertSummaryResponse from(TriagedAlert triaged) {
        Alert alert = triaged.alert();
        return new AlertSummaryResponse(alert.alertId().value(), triaged.status(), alert.rule().ruleId().value(),
                alert.rule().version().number(), alert.accountId().value(), alert.score().value(),
                alert.transferCount(), MoneyResponse.from(alert.totalAmount()), alert.detectedAt(),
                triaged.inCase().map(CaseId::value).orElse(null));
    }
}
