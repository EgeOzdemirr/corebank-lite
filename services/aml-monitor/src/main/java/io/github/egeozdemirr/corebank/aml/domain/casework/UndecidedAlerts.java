package io.github.egeozdemirr.corebank.aml.domain.casework;

import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import java.util.List;

/**
 * Alerts on a customer's accounts that wait in the queue.
 *
 * @param first the ones detected first, not always all of them
 * @param total how many there are
 */
public record UndecidedAlerts(List<AlertId> first, long total) {

    public static final UndecidedAlerts NONE = new UndecidedAlerts(List.of(), 0);

    public UndecidedAlerts {
        first = List.copyOf(first);
        if (first.size() > total) {
            throw new IllegalArgumentException("there are at least as many alerts as are listed");
        }
    }
}
