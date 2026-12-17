package io.github.egeozdemirr.corebank.generator.infrastructure.config;

import io.github.egeozdemirr.corebank.generator.application.SyntheticTrafficService;
import io.github.egeozdemirr.corebank.generator.application.HolderNameSource;
import io.github.egeozdemirr.corebank.generator.application.TrafficOutput;
import io.github.egeozdemirr.corebank.generator.infrastructure.contract.ContractEvents;
import io.github.egeozdemirr.corebank.generator.infrastructure.names.DatafakerHolderNames;
import io.github.egeozdemirr.corebank.generator.infrastructure.output.FileTrafficOutput;
import io.github.egeozdemirr.corebank.generator.infrastructure.output.KafkaTrafficOutput;
import io.github.egeozdemirr.corebank.generator.infrastructure.output.LabelLines;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.json.JsonMapper;

@Configuration
@EnableConfigurationProperties(GeneratorProperties.class)
class GeneratorConfig {

    @Bean
    ContractEvents contractEvents(JsonMapper jsonMapper) {
        return new ContractEvents(jsonMapper);
    }

    @Bean
    LabelLines labelLines(JsonMapper jsonMapper) {
        return new LabelLines(jsonMapper);
    }

    @Bean
    HolderNameSource holderNameSource() {
        return new DatafakerHolderNames();
    }

    /** Kafka is reached only when the run publishes there: a file run needs no broker. */
    @Bean
    TrafficOutput trafficOutput(GeneratorProperties properties, ContractEvents contractEvents,
                                LabelLines labelLines, JsonMapper jsonMapper,
                                ObjectProvider<KafkaTemplate<String, String>> kafkaTemplate) {
        return switch (properties.output()) {
            case FILE -> new FileTrafficOutput(properties.outputDirectory(), contractEvents, labelLines, jsonMapper);
            case KAFKA -> new KafkaTrafficOutput(kafkaTemplate.getObject(), contractEvents, labelLines,
                    properties.outputDirectory());
        };
    }

    @Bean
    SyntheticTrafficService trafficService(HolderNameSource holderNameSource, TrafficOutput trafficOutput) {
        return new SyntheticTrafficService(holderNameSource, trafficOutput);
    }

    @Bean
    GenerationRunner generationRunner(SyntheticTrafficService trafficService, GeneratorProperties properties) {
        return new GenerationRunner(trafficService, properties);
    }
}
