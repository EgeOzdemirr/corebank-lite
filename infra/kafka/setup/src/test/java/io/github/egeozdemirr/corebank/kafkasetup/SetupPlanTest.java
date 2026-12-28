package io.github.egeozdemirr.corebank.kafkasetup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SetupPlanTest {

    private static final int PARTITIONS = 3;

    private final Map<String, String> environment = new HashMap<>(Map.of(
            "TOPICS", " posted\n  failed ",
            "COMPACTED_TOPICS", "whitelist",
            "DEAD_LETTER_TOPICS", "dead",
            "PARTITIONS", String.valueOf(PARTITIONS),
            "RETENTION_MS", "700",
            "DEAD_LETTER_RETENTION_MS", "1400",
            "KAFKA_USERS", "one:ONE_PASSWORD",
            "ONE_PASSWORD", "synthetic"));

    @Test
    void eachKindOfTopic_hasItsOwnSettings() {
        assertThat(plan().topics()).containsExactly(
                new TopicSettings("posted", PARTITIONS, Map.of("retention.ms", "700")),
                new TopicSettings("failed", PARTITIONS, Map.of("retention.ms", "700")),
                new TopicSettings("whitelist", PARTITIONS,
                        Map.of("cleanup.policy", "compact", "min.compaction.lag.ms", "700")),
                new TopicSettings("dead", PARTITIONS, Map.of("retention.ms", "1400")));
    }

    @Test
    void compactedTopics_mayBeLeftOut() {
        environment.remove("COMPACTED_TOPICS");

        assertThat(plan().topics()).extracting(TopicSettings::name).containsExactly("posted", "failed", "dead");
    }

    @Test
    void aUser_hasThePasswordOfItsVariable_andNeverShowsIt() {
        assertThat(plan().users()).containsExactly(new ServiceUser("one", "synthetic"));
        assertThat(plan().toString()).contains("one").doesNotContain("synthetic");
    }

    @Test
    void aGrantListedTwice_isOneGrant() {
        assertThat(SetupPlan.from(environment, List.of("one --operation Read --topic a",
                "one --operation Read --topic a")).grants()).hasSize(1);
    }

    @Test
    void whatIsMissing_isNamed() {
        environment.put("ONE_PASSWORD", "");
        assertThatExceptionOfType(SetupException.class).isThrownBy(this::plan)
                .withMessage("ONE_PASSWORD is not set (see .env.example)");

        environment.put("KAFKA_USERS", "one");
        assertThatExceptionOfType(SetupException.class).isThrownBy(this::plan).withMessageEndingWith("but has one");
    }

    private SetupPlan plan() {
        return SetupPlan.from(environment, List.of());
    }
}
