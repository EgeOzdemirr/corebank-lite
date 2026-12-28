package io.github.egeozdemirr.corebank.kafkasetup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.awaitility.Awaitility.await;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.AlterConfigOp;
import org.apache.kafka.clients.admin.ConfigEntry;
import org.apache.kafka.common.acl.AclBindingFilter;
import org.apache.kafka.common.config.ConfigResource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

/**
 * Against a real broker, without logins: whether a password is accepted is faked here, and checked over SASL_SSL by the
 * end-to-end tests (KafkaSetupE2EIT). Every test uses names of its own.
 */
@Testcontainers
class KafkaSetupIT {

    private static final String KAFKA_IMAGE = "apache/kafka:4.3.1";
    private static final int PARTITIONS = 3;
    private static final Duration BROKER_CATCHES_UP = Duration.ofSeconds(30);

    @Container
    private static final KafkaContainer KAFKA = new KafkaContainer(KAFKA_IMAGE)
            .withEnv("KAFKA_AUTHORIZER_CLASS_NAME", "org.apache.kafka.metadata.authorizer.StandardAuthorizer")
            .withEnv("KAFKA_SUPER_USERS", "User:ANONYMOUS");
    @Container
    private static final KafkaContainer WITHOUT_AUTHORIZER = new KafkaContainer(KAFKA_IMAGE);

    private final Set<String> refusedUsers = new HashSet<>();
    private Admin admin;

    @BeforeEach
    void connect() {
        admin = Admin.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers()));
    }

    @AfterEach
    void disconnect() {
        admin.close();
    }

    @Test
    void whatIsMissing_isCreated_andASecondRunChangesNothing() throws Exception {
        assertThat(apply(plan("fresh", "700"))).containsExactly(new Summary("topics", 3, 0, 0),
                new Summary("users", 1, 0, 0), new Summary("grants", 2, 0, 0));

        assertThat(admin.describeTopics(List.of("fresh.deleted")).allTopicNames().get().get("fresh.deleted")
                .partitions()).hasSize(PARTITIONS);
        assertThat(setting("fresh.deleted", "retention.ms")).isEqualTo("700");
        assertThat(setting("fresh.compacted", "cleanup.policy")).isEqualTo("compact");
        assertThat(setting("fresh.compacted", "min.compaction.lag.ms")).isEqualTo("700");
        assertThat(setting("fresh.dead", "retention.ms")).isEqualTo("1400");
        assertThat(admin.describeAcls(AclBindingFilter.ANY).values().get())
                .containsAll(plan("fresh", "700").grants());

        assertThat(apply(plan("fresh", "700"))).containsExactly(new Summary("topics", 0, 0, 3),
                new Summary("users", 0, 0, 1), new Summary("grants", 0, 0, 2));
    }

    @Test
    void onlyWhatDiffers_isChanged_andOtherSettingsStay() throws Exception {
        apply(plan("changed", "700"));
        admin.incrementalAlterConfigs(Map.of(topic("changed.deleted"), List.of(
                new AlterConfigOp(new ConfigEntry("segment.ms", "60000"), AlterConfigOp.OpType.SET)))).all().get();
        refusedUsers.add("changed-user");

        assertThat(apply(plan("changed", "900"))).containsExactly(new Summary("topics", 0, 2, 1),
                new Summary("users", 0, 1, 0), new Summary("grants", 0, 0, 2));

        assertThat(setting("changed.deleted", "retention.ms")).isEqualTo("900");
        assertThat(setting("changed.deleted", "segment.ms")).isEqualTo("60000");
        assertThat(setting("changed.compacted", "min.compaction.lag.ms")).isEqualTo("900");
    }

    @Test
    void everyFailure_isNamed_andNothingAfterItIsDone() throws Exception {
        TopicSettings wrong = new TopicSettings("failing.one", PARTITIONS, Map.of("retention.ms", "soon"));
        TopicSettings wrongToo = new TopicSettings("failing.two", PARTITIONS, Map.of("no.such.setting", "1"));
        SetupPlan plan = new SetupPlan(List.of(wrong, wrongToo), plan("failing", "700").users(), List.of());

        assertThatExceptionOfType(SetupException.class).isThrownBy(() -> apply(plan))
                .withMessageContaining("creating topic failing.one failed")
                .withMessageContaining("creating topic failing.two failed");

        assertThat(admin.describeUserScramCredentials().all().get()).doesNotContainKey("failing-user");
    }

    @Test
    void aBrokerWithoutAnAuthorizer_isReportedWithTheCommandThatHelps() {
        try (Admin other = Admin.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG,
                WITHOUT_AUTHORIZER.getBootstrapServers()))) {
            GrantSetup grants = new GrantSetup(other);

            assertThatExceptionOfType(SetupException.class).isThrownBy(() -> grants.ensure(List.of()))
                    .withMessageContaining("--force-recreate kafka");
        }
    }

    @Test
    void theProgram_readsItsFilesAndTheEnvironment(@TempDir Path directory) throws IOException {
        Path settings = Files.writeString(directory.resolve("admin.properties"),
                "bootstrap.servers=" + KAFKA.getBootstrapServers());
        Path grants = Files.writeString(directory.resolve("grants"), "program-user --operation Read --topic program\n");
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        String[] arguments = {settings.toString(), grants.toString()};

        assertThat(KafkaSetup.run(arguments, environment("program", "700"), printer(output), printer(output)))
                .isTrue();
        assertThat(output.toString(StandardCharsets.UTF_8)).contains("kafka-setup: topics: 3 created",
                "kafka-setup: users: 1 created", "kafka-setup: grants: 1 created").doesNotContain("synthetic");
    }

    @Test
    void theProgram_saysWhatIsWrong() {
        ByteArrayOutputStream errors = new ByteArrayOutputStream();

        assertThat(KafkaSetup.run(new String[0], Map.of(), printer(errors), printer(errors))).isFalse();
        assertThat(KafkaSetup.run(new String[] {"none", "no-such-file"}, Map.of(), printer(errors), printer(errors)))
                .isFalse();
        assertThat(errors.toString(StandardCharsets.UTF_8)).contains("needs the admin client's settings",
                "kafka-setup: no-such-file");
    }

    private List<Summary> apply(SetupPlan plan) {
        List<Summary> summaries = new ArrayList<>();
        new KafkaSetup(admin, user -> !refusedUsers.contains(user.name())).apply(plan, summaries::add);
        await().atMost(BROKER_CATCHES_UP).ignoreExceptions().untilAsserted(() -> assertThatBrokerShows(plan));
        return summaries;
    }

    /**
     * The controller confirms a change before the broker shows it to a reader, usually some milliseconds later. A test
     * that reads at once, or runs the set-up again at once, would meet the state before the change.
     */
    private void assertThatBrokerShows(SetupPlan plan) throws Exception {
        for (TopicSettings topic : plan.topics()) {
            for (Map.Entry<String, String> expected : topic.settings().entrySet()) {
                assertThat(setting(topic.name(), expected.getKey())).isEqualTo(expected.getValue());
            }
        }
        assertThat(admin.listTopics().names().get())
                .containsAll(plan.topics().stream().map(TopicSettings::name).toList());
        assertThat(admin.describeUserScramCredentials().all().get())
                .containsKeys(plan.users().stream().map(ServiceUser::name).toArray(String[]::new));
        assertThat(admin.describeAcls(AclBindingFilter.ANY).values().get()).containsAll(plan.grants());
    }

    private static SetupPlan plan(String prefix, String retention) {
        return SetupPlan.from(environment(prefix, retention),
                List.of(prefix + "-user --operation Read --operation Write --topic " + prefix));
    }

    private static Map<String, String> environment(String prefix, String retention) {
        return new HashMap<>(Map.of(
                "TOPICS", prefix + ".deleted",
                "COMPACTED_TOPICS", prefix + ".compacted",
                "DEAD_LETTER_TOPICS", prefix + ".dead",
                "PARTITIONS", String.valueOf(PARTITIONS),
                "RETENTION_MS", retention,
                "DEAD_LETTER_RETENTION_MS", "1400",
                "KAFKA_USERS", prefix + "-user:USER_PASSWORD",
                "USER_PASSWORD", "synthetic-password"));
    }

    private String setting(String topic, String name) throws Exception {
        return admin.describeConfigs(List.of(topic(topic))).all().get().get(topic(topic)).get(name).value();
    }

    private static ConfigResource topic(String name) {
        return new ConfigResource(ConfigResource.Type.TOPIC, name);
    }

    private static PrintStream printer(ByteArrayOutputStream target) {
        return new PrintStream(target, true, StandardCharsets.UTF_8);
    }
}
