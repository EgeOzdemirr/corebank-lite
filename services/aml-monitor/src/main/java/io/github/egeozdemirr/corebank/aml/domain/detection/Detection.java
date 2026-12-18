package io.github.egeozdemirr.corebank.aml.domain.detection;

import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import java.util.List;
import java.util.Objects;

/** The outcome of one activity: the account's history with it recorded, and the alerts it raised. */
public record Detection(AccountHistory history, List<Alert> alerts) {

    public Detection {
        Objects.requireNonNull(history, "history");
        alerts = List.copyOf(Objects.requireNonNull(alerts, "alerts"));
    }
}
