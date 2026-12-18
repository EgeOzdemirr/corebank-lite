package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import static io.github.egeozdemirr.corebank.aml.support.TestActivities.hours;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.domain.detection.AccountActivity;
import io.github.egeozdemirr.corebank.aml.domain.detection.AccountHistory;
import io.github.egeozdemirr.corebank.aml.domain.detection.AccountOpening;
import io.github.egeozdemirr.corebank.aml.domain.detection.Movement;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleId;
import io.github.egeozdemirr.corebank.aml.support.TestActivities;
import java.nio.charset.StandardCharsets;
import org.apache.kafka.common.serialization.Serde;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** What detection keeps in Kafka reads back as it was written, and holds ids, amounts and times only. */
class StateJsonTest {

    private static final String TOPIC = "corebank.aml-monitor.detection-account-activity-repartition";
    private final StateJson json = new StateJson(JsonMapper.builder().build());
    private final TestActivities account = new TestActivities();

    @Test
    void activities_readBackAsWritten() {
        Serde<AccountActivity> serde = json.activitySerde();
        AccountOpening opening = account.opened(hours(0));
        Movement movement = account.in("1500.50", hours(1));

        for (AccountActivity activity : new AccountActivity[] {opening, movement}) {
            byte[] written = serde.serializer().serialize(TOPIC, activity);

            assertThat(serde.deserializer().deserialize(TOPIC, written)).isEqualTo(activity);
        }
    }

    @Test
    void histories_readBackAsWritten() {
        Serde<AccountHistory> serde = json.historySerde();
        AccountHistory history = account.history(account.opened(hours(0)), account.out("46000.00", hours(1)),
                account.in("10.00", hours(2))).alerted(new RuleId("R01"), TestActivities.START.plus(hours(1)))
                .alerted(new RuleId("R04"), TestActivities.START.plus(hours(1)));

        byte[] written = serde.serializer().serialize(TOPIC, history);

        assertThat(serde.deserializer().deserialize(TOPIC, written)).isEqualTo(history);
        assertThat(new String(written, StandardCharsets.UTF_8))
                .contains("\"alertedUntil\":{\"R01\":", "\"direction\":\"OUTGOING\"", "\"amount\":\"46000.00\"");
    }

    /** State written before R06 holds movements without a counterparty; they read back as with no account. */
    @Test
    void aMovementWrittenWithoutACounterparty_readsBackWithNone() {
        Movement movement = account.in("1500.50", hours(1));
        String written = new String(json.activitySerde().serializer().serialize(TOPIC, movement),
                StandardCharsets.UTF_8);
        String earlier = written.replaceAll(",?\"counterparty\":\"[^\"]+\"", "");

        AccountActivity read = json.activitySerde().deserializer().deserialize(TOPIC,
                earlier.getBytes(StandardCharsets.UTF_8));

        assertThat(earlier).doesNotContain("counterparty");
        assertThat(read).isInstanceOfSatisfying(Movement.class, restored -> {
            assertThat(restored.counterparty()).isNull();
            assertThat(restored.isWith(movement.counterparty())).isFalse();
        });
    }

    @Test
    void anEmptyHistory_readsBackEmpty() {
        Serde<AccountHistory> serde = json.historySerde();

        assertThat(serde.deserializer().deserialize(TOPIC, serde.serializer().serialize(TOPIC, account.empty())))
                .isEqualTo(account.empty());
    }
}
