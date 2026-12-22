package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsAlert;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.SuppressedMatch;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistScreening;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.micrometer.core.instrument.Counter;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.kstream.Consumed;
import org.apache.kafka.streams.kstream.Joined;
import org.apache.kafka.streams.kstream.KStream;
import org.apache.kafka.streams.kstream.KTable;
import org.apache.kafka.streams.kstream.Materialized;
import org.apache.kafka.streams.kstream.Named;
import org.apache.kafka.streams.kstream.Produced;
import org.apache.kafka.streams.kstream.Repartitioned;
import tools.jackson.databind.json.JsonMapper;

/**
 * The whitelist in detection (ADR-0031): each match is asked against the latest state of its grouping key on the
 * compacted topic {@code banking.aml.whitelist.v1}. A covered match becomes an event on
 * {@code banking.aml.suppressions.v1}, keyed by the account; every other match goes on to raise its alert.
 *
 * <p>Matches are repartitioned by grouping key to meet the whitelist's partition: ids, amounts and times, never a name.
 * A global table would need no repartitioning, but Kafka Streams cannot replace its thread once it has failed, and a
 * failure must never stop detection for good (ADR-0010, ADR-0028).
 */
final class SanctionsWhitelist {

    static final String STORE = "sanctions-whitelist";
    static final String MATCHES = "sanctions-matches";

    private final WhitelistScreening screening;
    private final JsonMapper jsonMapper;
    private final DetectionStores stores;
    private final Counter suppressed;

    SanctionsWhitelist(WhitelistScreening screening, JsonMapper jsonMapper, DetectionStores stores,
                       Counter suppressed) {
        this.screening = screening;
        this.jsonMapper = jsonMapper;
        this.stores = stores;
        this.suppressed = suppressed;
    }

    /** The matches no approval covers. */
    KStream<String, SanctionsAlert> uncovered(StreamsBuilder builder, KStream<String, SanctionsAlert> matches) {
        WhitelistReader reader = new WhitelistReader(jsonMapper);
        SanctionsAlertJson json = new SanctionsAlertJson(jsonMapper);
        KTable<String, byte[]> whitelist = builder.table(EventCatalog.AML_WHITELIST_ENTRY_CHANGED_V1.topic(),
                Consumed.with(Serdes.String(), Serdes.ByteArray()).withName("whitelist-entries"),
                Materialized.<String, byte[]>as(stores.keyValueStore(STORE)));
        KStream<String, ScreenedMatch> screened = matches
                .selectKey((key, alert) -> alert.groupingKey().toString(), Named.as("matches-by-grouping-key"))
                .repartition(Repartitioned.with(Serdes.String(), json.serde()).withName(MATCHES))
                .leftJoin(whitelist, (alert, state) -> new ScreenedMatch(alert,
                                screening.suppress(alert, reader.read(state))),
                        Joined.<String, SanctionsAlert, byte[]>as("whitelist-check"));
        publish(screened.flatMapValues(ScreenedMatch::suppressed, Named.as("suppressed-matches")));
        return screened.flatMapValues(ScreenedMatch::raised, Named.as("uncovered-matches"));
    }

    private void publish(KStream<String, SuppressedMatch> suppressions) {
        SuppressionMessages messages = new SuppressionMessages(jsonMapper);
        suppressions.peek((key, match) -> suppressed.increment(), Named.as("suppression-count"))
                .selectKey((key, match) -> match.alert().alert().accountId().toString(),
                        Named.as("suppressed-accounts"))
                .processValues(() -> new AlertPublication<SuppressedMatch>(SuppressionMessages::eventIdOf,
                        messages::write), Named.as("suppression-publication"))
                .to(EventCatalog.AML_MATCH_SUPPRESSED_V1.topic(), Produced.with(Serdes.String(), Serdes.ByteArray())
                        .withName("suppressions"));
    }
}
