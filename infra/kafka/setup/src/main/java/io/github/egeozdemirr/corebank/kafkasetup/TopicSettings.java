package io.github.egeozdemirr.corebank.kafkasetup;

import java.util.Map;

/** A topic as it should be; the settings are those that differ from the broker's defaults. */
public record TopicSettings(String name, int partitions, Map<String, String> settings) {

    public TopicSettings {
        settings = Map.copyOf(settings);
    }
}
