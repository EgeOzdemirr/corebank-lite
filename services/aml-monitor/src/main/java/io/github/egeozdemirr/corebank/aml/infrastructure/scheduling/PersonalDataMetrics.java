package io.github.egeozdemirr.corebank.aml.infrastructure.scheduling;

import io.github.egeozdemirr.corebank.aml.application.KeepAlertPartiesService;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.MultiGauge;
import io.micrometer.core.instrument.Tags;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * What happens to personal data in aml-monitor (ADR-0030), as Prometheus sees it: parties kept, released, marked
 * unavailable and erased ({@code aml_parties_*_total}); whitelist notes erased
 * ({@code aml_whitelist_notes_erased_total}); held parties older than the hold, read from the database at every scrape
 * so that a stopped job shows ({@code aml_parties_overdue}); and rows per field key
 * ({@code aml_personal_data_rows{key_id}}), which says when an old key protects nothing and can be destroyed.
 */
@Component
class PersonalDataMetrics {

    static final String KEPT = "aml.parties.kept";
    static final String RELEASED = "aml.parties.released";
    static final String UNAVAILABLE = "aml.parties.unavailable";
    static final String ERASED = "aml.parties.erased";
    static final String NOTES_ERASED = "aml.whitelist.notes.erased";
    static final String OVERDUE = "aml.parties.overdue";
    static final String ROWS_BY_KEY = "aml.personal.data.rows";
    static final String KEY_TAG = "key_id";

    private final Counter kept;
    private final Counter released;
    private final Counter unavailable;
    private final Counter erased;
    private final Counter notesErased;
    private final MultiGauge rowsByKey;

    PersonalDataMetrics(MeterRegistry meters, KeepAlertPartiesService hold) {
        kept = Counter.builder(KEPT).description("Parties of alerted transfers kept from the hold").register(meters);
        released = Counter.builder(RELEASED).description("Held parties released (deleted) after the hold")
                .register(meters);
        unavailable = Counter.builder(UNAVAILABLE)
                .description("Alerted transfers whose parties were gone before they could be kept").register(meters);
        erased = Counter.builder(ERASED).description("Kept parties erased when their retention period ended")
                .register(meters);
        notesErased = Counter.builder(NOTES_ERASED)
                .description("Notes of whitelist entries erased when their retention period ended").register(meters);
        Gauge.builder(OVERDUE, hold, KeepAlertPartiesService::countOverdue)
                .description("Held parties older than the hold: above zero while the hold job does not keep up")
                .register(meters);
        rowsByKey = MultiGauge.builder(ROWS_BY_KEY)
                .description("Rows with personal data by the id of the field key that encrypted them")
                .register(meters);
    }

    void kept(int count) {
        kept.increment(count);
    }

    void released(int count) {
        released.increment(count);
    }

    void unavailable(int count) {
        unavailable.increment(count);
    }

    void erased(int count) {
        erased.increment(count);
    }

    void notesErased(int count) {
        notesErased.increment(count);
    }

    void rowsByKey(Map<Integer, Long> rows) {
        rowsByKey.register(rows.entrySet().stream()
                .map(entry -> MultiGauge.Row.of(Tags.of(KEY_TAG, entry.getKey().toString()), entry.getValue()))
                .toList(), true);
    }
}
