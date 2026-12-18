package io.github.egeozdemirr.corebank.aml.domain.detection;

import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import java.util.List;
import java.util.Objects;

/**
 * An account's opening that arrived after transfers of the account were already evaluated (ADR-0028): the transfers
 * the rules that need the opening evaluated again, and the alerts that raised. Openings come from account-service and
 * transfers from transfer-service, so nothing orders the two.
 */
public record LateOpening(int transfersEvaluatedAgain, List<Alert> alerts) {

    public LateOpening {
        if (transfersEvaluatedAgain < 0) {
            throw new IllegalArgumentException("transfersEvaluatedAgain must not be negative");
        }
        alerts = List.copyOf(Objects.requireNonNull(alerts, "alerts"));
    }
}
