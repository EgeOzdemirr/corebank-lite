package io.github.egeozdemirr.corebank.aml.domain.detection;

import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The outcome of one activity: the account's history with it recorded, every alert it raised, and whether it was an
 * opening that arrived after transfers of its account (whose alerts are among {@code alerts}).
 */
public record Detection(AccountHistory history, List<Alert> alerts, Optional<LateOpening> lateOpening) {

    public Detection {
        Objects.requireNonNull(history, "history");
        alerts = List.copyOf(Objects.requireNonNull(alerts, "alerts"));
        Objects.requireNonNull(lateOpening, "lateOpening");
    }

    /** An activity that was not a late opening. */
    public Detection(AccountHistory history, List<Alert> alerts) {
        this(history, alerts, Optional.empty());
    }
}
