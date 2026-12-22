package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyName;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.PartyScreening;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsAlert;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsScreening;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ScreenedParty;
import io.github.egeozdemirr.corebank.aml.infrastructure.sanctions.ShippedLists;
import io.github.egeozdemirr.corebank.aml.support.ConfiguredNameMatching;
import io.github.egeozdemirr.corebank.aml.support.TestRules;
import io.github.egeozdemirr.corebank.aml.support.TestWhitelist;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.apache.kafka.common.serialization.Serde;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** A match waits on an internal topic for the whitelist's answer: it reads back as written, and holds no name. */
class SanctionsAlertJsonTest {

    private static final String TOPIC = "corebank.aml-monitor.detection-sanctions-matches-repartition";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void aMatch_readsBackAsWritten_withoutAName() {
        String listedName = TestWhitelist.listedEntry().primaryName().value();
        SanctionsAlert alert = matchOf(listedName);
        Serde<SanctionsAlert> serde = new SanctionsAlertJson(JSON).serde();

        byte[] written = serde.serializer().serialize(TOPIC, alert);

        assertThat(serde.deserializer().deserialize(TOPIC, written)).isEqualTo(alert);
        assertThat(new String(written, StandardCharsets.UTF_8)).doesNotContainIgnoringCase(listedName.split(" ")[0]);
    }

    /** A renamed component would leave the matches in flight during an update unreadable. */
    @Test
    void theFormStaysTheSame() {
        JsonNode written = JSON.readTree(new SanctionsAlertJson(JSON).serde().serializer().serialize(TOPIC,
                matchOf(TestWhitelist.listedEntry().primaryName().value())));

        assertThat(written.propertyNames()).containsExactlyInAnyOrder("alert", "match");
        assertThat(written.get("alert").propertyNames()).containsExactlyInAnyOrder("alertId", "rule",
                "parameterDigest", "accountId", "triggeringEvents", "transfers", "window", "transferCount",
                "totalAmount", "thresholdAmount", "score", "detectedAt");
        assertThat(written.get("match").propertyNames()).containsExactlyInAnyOrder("source", "listVersion", "entry",
                "similarity");
    }

    private static SanctionsAlert matchOf(String name) {
        ConfiguredNameMatching matching = new ConfiguredNameMatching();
        return new PartyScreening(TestRules.sanctionsScreening(1), new SanctionsScreening(matching.normaliser(),
                matching.matcher(), ShippedLists.inForce())).screen(new ScreenedParty(
                        new EventId(UUID.randomUUID()), Instant.parse("2026-11-02T08:00:00.123456Z"),
                        new AccountId(UUID.randomUUID()), List.of(new TransferId(UUID.randomUUID())),
                        TestRules.lira("12000.00"), new PartyName(name))).orElseThrow();
    }
}
