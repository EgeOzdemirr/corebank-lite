package io.github.egeozdemirr.corebank.aml.domain.casework;

import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.exception.DomainException;
import io.github.egeozdemirr.corebank.aml.domain.exception.ErrorCategory;
import java.io.Serial;
import java.util.Map;

/**
 * A closure is not approved while the customer has alerts nobody has decided on (ADR-0032): one of them could change
 * the conclusion. The refusal lists them.
 */
public final class UndecidedAlertsException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final transient UndecidedAlerts alerts;

    UndecidedAlertsException(UndecidedAlerts alerts) {
        super(ErrorCategory.CONFLICT, "CUSTOMER_HAS_UNDECIDED_ALERTS", "The customer has " + alerts.total()
                + " undecided alert(s); send the case back, or have them decided first");
        this.alerts = alerts;
    }

    @Override
    public Map<String, Object> details() {
        return Map.of("undecidedAlertIds", alerts.first().stream().map(AlertId::value).toList(),
                "undecidedAlertCount", alerts.total());
    }
}
