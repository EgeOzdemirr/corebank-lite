package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.domain.detection.AccountActivity;
import io.github.egeozdemirr.corebank.aml.domain.detection.AccountHistory;
import io.github.egeozdemirr.corebank.aml.domain.detection.Detection;
import io.github.egeozdemirr.corebank.aml.domain.detection.Detector;
import org.apache.kafka.streams.processor.api.FixedKeyProcessor;
import org.apache.kafka.streams.processor.api.FixedKeyProcessorContext;
import org.apache.kafka.streams.processor.api.FixedKeyRecord;
import org.apache.kafka.streams.state.KeyValueStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs the rules on each activity of an account, keyed by the account (ADR-0028): loads the account's history from its
 * state store, lets the {@link Detector} decide, stores the new history and passes on each alert. Under exactly once
 * the history and the alerts are written in one transaction.
 */
final class RuleEvaluation implements FixedKeyProcessor<String, AccountActivity, Alert> {

    private static final Logger LOG = LoggerFactory.getLogger(RuleEvaluation.class);

    private final Detector detector;
    private final String storeName;
    private FixedKeyProcessorContext<String, Alert> context;
    private KeyValueStore<String, AccountHistory> histories;

    RuleEvaluation(Detector detector, String storeName) {
        this.detector = detector;
        this.storeName = storeName;
    }

    @Override
    public void init(FixedKeyProcessorContext<String, Alert> context) {
        this.context = context;
        this.histories = context.getStateStore(storeName);
    }

    @Override
    public void process(FixedKeyRecord<String, AccountActivity> record) {
        AccountActivity activity = record.value();
        String account = activity.account().toString();
        AccountHistory before = histories.get(account);
        Detection detection = detector.detect(before == null ? AccountHistory.empty(activity.account()) : before,
                activity);
        histories.put(account, detection.history());
        for (Alert alert : detection.alerts()) {
            LOG.info("Alert raised: alertId={} rule={} accountId={} transfers={}", alert.alertId(), alert.rule(),
                    alert.accountId(), alert.transferCount());
            context.forward(record.withValue(alert));
        }
    }
}
