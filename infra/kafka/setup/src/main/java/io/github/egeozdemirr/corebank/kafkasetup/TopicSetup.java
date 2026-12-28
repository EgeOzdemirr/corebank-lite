package io.github.egeozdemirr.corebank.kafkasetup;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AlterConfigOp;
import org.apache.kafka.clients.admin.Config;
import org.apache.kafka.clients.admin.ConfigEntry;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.config.ConfigResource;

/**
 * Creates the topics that are missing, and changes a setting of an existing one only where it differs. Partitions are
 * never changed: a key would move to another partition and lose its order.
 */
final class TopicSetup {

    /** One broker (ADR-0025). */
    private static final short REPLICATION_FACTOR = 1;

    private final Admin admin;

    TopicSetup(Admin admin) {
        this.admin = admin;
    }

    Summary ensure(List<TopicSettings> topics) {
        Set<String> existing = Calls.answerOf("reading the topics", admin.listTopics().names());
        List<TopicSettings> missing = topics.stream().filter(topic -> !existing.contains(topic.name())).toList();
        create(missing);
        int changed = correct(topics.stream().filter(topic -> existing.contains(topic.name())).toList());
        return new Summary("topics", missing.size(), changed, topics.size() - missing.size() - changed);
    }

    private void create(List<TopicSettings> topics) {
        Calls.waitForAll(name -> "creating topic " + name, admin.createTopics(topics.stream()
                .map(topic -> new NewTopic(topic.name(), Optional.of(topic.partitions()),
                        Optional.of(REPLICATION_FACTOR)).configs(topic.settings()))
                .toList()).values());
    }

    private int correct(List<TopicSettings> topics) {
        Map<ConfigResource, Config> current = Calls.answerOf("reading the topics' settings",
                admin.describeConfigs(topics.stream().map(TopicSetup::resource).toList()).all());
        Map<ConfigResource, Collection<AlterConfigOp>> corrections = topics.stream()
                .collect(Collectors.toMap(TopicSetup::resource,
                        topic -> differences(topic, current.get(resource(topic)))));
        corrections.values().removeIf(Collection::isEmpty);
        Calls.waitForAll(resource -> "changing the settings of topic " + resource.name(),
                admin.incrementalAlterConfigs(corrections).values());
        return corrections.size();
    }

    /** Only a setting of the topic itself counts: one that comes from the broker would change with the broker. */
    private static Collection<AlterConfigOp> differences(TopicSettings topic, Config current) {
        return topic.settings().entrySet().stream()
                .filter(setting -> {
                    ConfigEntry entry = current.get(setting.getKey());
                    return entry == null || entry.source() != ConfigEntry.ConfigSource.DYNAMIC_TOPIC_CONFIG
                            || !setting.getValue().equals(entry.value());
                })
                .map(setting -> new AlterConfigOp(new ConfigEntry(setting.getKey(), setting.getValue()),
                        AlterConfigOp.OpType.SET))
                .toList();
    }

    private static ConfigResource resource(TopicSettings topic) {
        return new ConfigResource(ConfigResource.Type.TOPIC, topic.name());
    }
}
