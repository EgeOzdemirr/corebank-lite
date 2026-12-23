package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.domain.detection.MonitoredEvent;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.PartyScreening;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsAlert;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.kstream.KStream;
import org.apache.kafka.streams.kstream.Named;
import org.apache.kafka.streams.kstream.Produced;

/**
 * Sanctions screening in detection (R05, ADR-0031): the names each checked, deduplicated event gives account holders
 * are screened as the event passes. Each listed entry a name matches goes its own way: a match no whitelist entry
 * covers is an alert on the account the name belongs to, keyed by it on {@code banking.aml.alerts.v1}. The name is
 * gone once screening has answered: what is repartitioned, kept or published after it holds the match's identifiers
 * and similarity only.
 */
final class ScreeningTopology {

    private final PartyScreening screening;
    private final SanctionsWhitelist whitelist;
    private final AlertMessages messages;

    ScreeningTopology(PartyScreening screening, SanctionsWhitelist whitelist, AlertMessages messages) {
        this.screening = screening;
        this.whitelist = whitelist;
        this.messages = messages;
    }

    void screen(StreamsBuilder builder, KStream<String, MonitoredEvent> monitored) {
        KStream<String, SanctionsAlert> matches = monitored
                .flatMapValues(MonitoredEvent::parties, Named.as("screened-parties"))
                .flatMapValues(screening::screen, Named.as("sanctions-screening"));
        whitelist.uncovered(builder, matches)
                .selectKey((key, alert) -> alert.alert().accountId().toString(), Named.as("matched-accounts"))
                .processValues(() -> new AlertPublication<SanctionsAlert>(AlertMessages::eventIdOf,
                        messages::write), Named.as("sanctions-alert-publication"))
                .to(EventCatalog.AML_ALERT_RAISED_V1.topic(), Produced.with(Serdes.String(), Serdes.ByteArray())
                        .withName("sanctions-alerts"));
    }
}
