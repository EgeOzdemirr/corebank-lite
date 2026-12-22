package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.domain.detection.AccountActivity;
import io.github.egeozdemirr.corebank.aml.domain.detection.Detector;
import io.github.egeozdemirr.corebank.aml.domain.detection.MonitoredEvent;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.util.List;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.streams.KeyValue;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.kstream.KStream;
import org.apache.kafka.streams.kstream.Named;
import org.apache.kafka.streams.kstream.Produced;
import org.apache.kafka.streams.kstream.Repartitioned;
import org.apache.kafka.streams.state.Stores;

/**
 * The rules' part of detection (ADR-0028). Each accepted event becomes activities of its accounts, and a transfer one
 * of each of its two accounts; they are repartitioned by account, so that one task sees everything about an account,
 * and evaluated against the account's history. Alerts go to {@code banking.aml.alerts.v1}, keyed by the account. The
 * repartition topic and the history store's changelog are internal topics under the application id.
 */
final class RuleTopology {

    static final String ACCOUNT_HISTORIES = "account-histories";
    static final String ACCOUNT_ACTIVITY = "account-activity";

    private final Detector detector;
    private final AlertMessages messages;
    private final StateJson stateJson;
    private final DetectionStores stores;
    private final LateOpeningMetrics lateOpenings;

    RuleTopology(Detector detector, AlertMessages messages, StateJson stateJson, DetectionStores stores,
                 LateOpeningMetrics lateOpenings) {
        this.detector = detector;
        this.lateOpenings = lateOpenings;
        this.messages = messages;
        this.stateJson = stateJson;
        this.stores = stores;
    }

    KStream<String, Alert> raiseAlerts(StreamsBuilder builder, KStream<String, MonitoredEvent> monitored) {
        builder.addStateStore(Stores.keyValueStoreBuilder(stores.keyValueStore(ACCOUNT_HISTORIES),
                Serdes.String(), stateJson.historySerde()));
        KStream<String, Alert> alerts = monitored
                .flatMap((key, event) -> byAccount(event.activities()), Named.as("account-activities"))
                .repartition(Repartitioned.with(Serdes.String(), stateJson.activitySerde()).withName(ACCOUNT_ACTIVITY))
                .processValues(() -> new RuleEvaluation(detector, ACCOUNT_HISTORIES, lateOpenings),
                        Named.as("rule-evaluation"), ACCOUNT_HISTORIES);
        alerts.processValues(() -> new AlertPublication<Alert>(AlertMessages::eventIdOf, messages::write),
                        Named.as("alert-publication"))
                .to(EventCatalog.AML_ALERT_RAISED_V1.topic(), Produced.with(Serdes.String(), Serdes.ByteArray())
                        .withName("alerts"));
        return alerts;
    }

    private static List<KeyValue<String, AccountActivity>> byAccount(List<AccountActivity> activities) {
        return activities.stream().map(activity -> KeyValue.pair(activity.account().toString(), activity)).toList();
    }
}
