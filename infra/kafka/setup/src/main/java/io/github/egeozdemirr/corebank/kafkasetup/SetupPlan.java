package io.github.egeozdemirr.corebank.kafkasetup;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.apache.kafka.common.acl.AclBinding;
import org.apache.kafka.common.config.TopicConfig;

/** Everything Kafka should have, read from the environment of kafka-init and the grants that acls.sh lists. */
public record SetupPlan(List<TopicSettings> topics, List<ServiceUser> users, List<AclBinding> grants) {

    private static final String BLANKS = "\\s+";
    private static final char USER_SEPARATOR = ':';

    public SetupPlan {
        topics = List.copyOf(topics);
        users = List.copyOf(users);
        grants = List.copyOf(grants);
    }

    public static SetupPlan from(Map<String, String> environment, List<String> grantLines) {
        return new SetupPlan(topicsIn(environment), usersIn(environment),
                grantLines.stream().map(Grants::parse).flatMap(List::stream).distinct().toList());
    }

    private static List<TopicSettings> topicsIn(Map<String, String> environment) {
        int partitions = Integer.parseInt(required(environment, "PARTITIONS"));
        String retention = required(environment, "RETENTION_MS");
        Map<String, String> deleted = Map.of(TopicConfig.RETENTION_MS_CONFIG, retention);
        // The latest message of every key for good, and every message for at least as long as elsewhere (ADR-0031).
        Map<String, String> compacted = Map.of(
                TopicConfig.CLEANUP_POLICY_CONFIG, TopicConfig.CLEANUP_POLICY_COMPACT,
                TopicConfig.MIN_COMPACTION_LAG_MS_CONFIG, retention);
        Map<String, String> deadLetters =
                Map.of(TopicConfig.RETENTION_MS_CONFIG, required(environment, "DEAD_LETTER_RETENTION_MS"));

        List<TopicSettings> topics = new ArrayList<>();
        words(required(environment, "TOPICS")).forEach(name ->
                topics.add(new TopicSettings(name, partitions, deleted)));
        words(environment.getOrDefault("COMPACTED_TOPICS", "")).forEach(name ->
                topics.add(new TopicSettings(name, partitions, compacted)));
        words(required(environment, "DEAD_LETTER_TOPICS")).forEach(name ->
                topics.add(new TopicSettings(name, partitions, deadLetters)));
        return topics;
    }

    /** KAFKA_USERS lists each user with the variable that holds its password, as user:VARIABLE. */
    private static List<ServiceUser> usersIn(Map<String, String> environment) {
        return words(required(environment, "KAFKA_USERS")).map(entry -> {
            int separator = entry.indexOf(USER_SEPARATOR);
            if (separator <= 0) {
                throw new SetupException("KAFKA_USERS must list user:PASSWORD_VARIABLE, but has " + entry);
            }
            return new ServiceUser(entry.substring(0, separator),
                    required(environment, entry.substring(separator + 1)));
        }).toList();
    }

    private static Stream<String> words(String text) {
        return Arrays.stream(text.split(BLANKS)).filter(word -> !word.isEmpty());
    }

    private static String required(Map<String, String> environment, String variable) {
        String value = environment.get(variable);
        if (value == null || value.isBlank()) {
            throw new SetupException(variable + " is not set (see .env.example)");
        }
        return value;
    }
}
