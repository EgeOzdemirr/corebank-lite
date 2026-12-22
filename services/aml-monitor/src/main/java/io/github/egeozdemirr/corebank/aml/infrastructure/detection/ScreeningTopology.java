package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.domain.detection.MonitoredEvent;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.PartyScreening;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsAlert;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.streams.kstream.KStream;
import org.apache.kafka.streams.kstream.Named;
import org.apache.kafka.streams.kstream.Produced;

/**
 * Sanctions screening in detection (R05, ADR-0031): the names each checked, deduplicated event gives account holders
 * are screened as the event passes, and a match is an alert on the account the name belongs to, keyed by it on
 * {@code banking.aml.alerts.v1}. Nothing here keeps state and nothing is repartitioned, so a name reaches no state
 * store or internal topic; only the match's identifiers and similarity are published.
 */
final class ScreeningTopology {

    private final PartyScreening screening;
    private final AlertMessages messages;

    ScreeningTopology(PartyScreening screening, AlertMessages messages) {
        this.screening = screening;
        this.messages = messages;
    }

    void screen(KStream<String, MonitoredEvent> monitored) {
        monitored.flatMapValues(MonitoredEvent::parties, Named.as("screened-parties"))
                .flatMapValues(party -> screening.screen(party).stream().toList(), Named.as("sanctions-screening"))
                .selectKey((key, alert) -> alert.alert().accountId().toString(), Named.as("matched-accounts"))
                .processValues(() -> new AlertPublication<SanctionsAlert>(AlertMessages::eventIdOf,
                        messages::write), Named.as("sanctions-alert-publication"))
                .to(EventCatalog.AML_ALERT_RAISED_V1.topic(), Produced.with(Serdes.String(), Serdes.ByteArray())
                        .withName("sanctions-alerts"));
    }
}
