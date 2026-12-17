package io.github.egeozdemirr.corebank.generator.infrastructure.output;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.generator.application.SyntheticTrafficService;
import io.github.egeozdemirr.corebank.generator.domain.GeneratedTraffic;
import io.github.egeozdemirr.corebank.generator.domain.SyntheticEvent.TransferPosting;
import io.github.egeozdemirr.corebank.generator.infrastructure.contract.ContractEvents;
import io.github.egeozdemirr.corebank.generator.infrastructure.names.DatafakerHolderNames;
import io.github.egeozdemirr.corebank.generator.support.TestSettings;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.json.JsonMapper;

/** Publishes a run to a real broker and reads it back as a consumer would. */
class KafkaTrafficOutputIT {

    private static final String KAFKA_IMAGE = "apache/kafka:4.3.1";
    private static final int PARTITIONS = 3;
    private static final short REPLICAS = 1;
    private static final Duration POLL = Duration.ofSeconds(1);
    private static final int EMPTY_POLLS_BEFORE_DONE = 5;
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final KafkaContainer KAFKA = new KafkaContainer(DockerImageName.parse(KAFKA_IMAGE));

    @TempDir
    private Path labels;

    @BeforeAll
    static void startKafka() throws Exception {
        KAFKA.start();
        try (Admin admin = Admin.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG,
                KAFKA.getBootstrapServers()))) {
            admin.createTopics(List.of(
                    new NewTopic(EventCatalog.ACCOUNT_OPENED_V1.topic(), PARTITIONS, REPLICAS),
                    new NewTopic(EventCatalog.TRANSFER_POSTED_V1.topic(), PARTITIONS, REPLICAS))).all().get();
        }
    }

    @AfterAll
    static void stopKafka() {
        KAFKA.stop();
    }

    @Test
    void aRun_reachesItsTopics_keyedWithTheRelaysHeaders_eachAccountInOrder() throws IOException {
        DefaultKafkaProducerFactory<String, String> producers = new DefaultKafkaProducerFactory<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true));
        KafkaTrafficOutput output = new KafkaTrafficOutput(new KafkaTemplate<>(producers),
                new ContractEvents(JSON), new LabelLines(JSON), labels);

        GeneratedTraffic traffic = new SyntheticTrafficService(new DatafakerHolderNames(), output)
                .run(TestSettings.small());
        producers.destroy();

        List<ConsumerRecord<String, String>> records = readAll();
        assertThat(records).hasSize(traffic.events().size());
        assertThat(Files.readAllLines(labels.resolve(LabelLines.FILE_NAME))).hasSize(traffic.labels().size());
        Map<String, List<String>> publishedTransfersByKey = new HashMap<>();
        for (ConsumerRecord<String, String> record : records) {
            String eventId = header(record, "eventId");
            assertThat(JSON.readTree(record.value()).get("eventId").stringValue()).isEqualTo(eventId);
            assertThat(header(record, "eventType")).isIn("AccountOpened", "TransferPosted");
            assertThat(header(record, "schemaVersion")).isEqualTo("1");
            if (record.topic().equals(EventCatalog.TRANSFER_POSTED_V1.topic())) {
                publishedTransfersByKey.computeIfAbsent(record.key(), key -> new ArrayList<>()).add(eventId);
            }
        }
        assertThat(publishedTransfersByKey).isEqualTo(generatedTransfersByKey(traffic));
    }

    /** Kafka keeps order within a partition, and one key stays on one partition: each account's transfers in order. */
    private static Map<String, List<String>> generatedTransfersByKey(GeneratedTraffic traffic) {
        Map<String, List<String>> byKey = new HashMap<>();
        traffic.events().stream().filter(TransferPosting.class::isInstance).forEach(event -> byKey
                .computeIfAbsent(event.partitionKey().toString(), key -> new ArrayList<>())
                .add(event.eventId().toString()));
        return byKey;
    }

    private static List<ConsumerRecord<String, String>> readAll() {
        Properties settings = new Properties();
        settings.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        settings.put(ConsumerConfig.GROUP_ID_CONFIG, "synthetic-generator-it");
        settings.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        settings.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        settings.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        List<ConsumerRecord<String, String>> records = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(settings)) {
            consumer.subscribe(List.of(EventCatalog.ACCOUNT_OPENED_V1.topic(),
                    EventCatalog.TRANSFER_POSTED_V1.topic()));
            int emptyPolls = 0;
            while (emptyPolls < EMPTY_POLLS_BEFORE_DONE) {
                int before = records.size();
                consumer.poll(POLL).forEach(records::add);
                emptyPolls = records.size() == before ? emptyPolls + 1 : 0;
            }
        }
        return records;
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        return new String(record.headers().lastHeader(name).value(), StandardCharsets.UTF_8);
    }
}
