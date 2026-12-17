package io.github.egeozdemirr.corebank.generator.infrastructure.config;

import io.github.egeozdemirr.corebank.generator.application.SyntheticTrafficService;
import io.github.egeozdemirr.corebank.generator.domain.GeneratedTraffic;
import io.github.egeozdemirr.corebank.generator.domain.Label;
import io.github.egeozdemirr.corebank.generator.domain.SyntheticEvent;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;

/** Runs once at start-up and reports counts only: no name, IBAN or amount reaches the log. */
final class GenerationRunner implements ApplicationRunner {

    private static final Logger LOG = LoggerFactory.getLogger(GenerationRunner.class);

    private final SyntheticTrafficService trafficService;
    private final GeneratorProperties properties;

    GenerationRunner(SyntheticTrafficService trafficService, GeneratorProperties properties) {
        this.trafficService = trafficService;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments arguments) {
        GeneratedTraffic traffic = trafficService.run(properties.traffic());
        LOG.info("Synthetic traffic written: seed={} output={} directory={} events={} labels={}",
                properties.traffic().seed(), properties.output(), properties.outputDirectory(),
                countBy(traffic.events().stream().map(GenerationRunner::eventType)),
                countBy(traffic.labels().stream().map(GenerationRunner::labelKind)));
    }

    private static String eventType(SyntheticEvent event) {
        return event.getClass().getSimpleName();
    }

    private static String labelKind(Label label) {
        return label.pattern() + "/" + label.expectation();
    }

    private static Map<String, Long> countBy(Stream<String> kinds) {
        return kinds.collect(Collectors.groupingBy(Function.identity(), TreeMap::new, Collectors.counting()));
    }
}
