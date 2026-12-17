package io.github.egeozdemirr.corebank.generator.application;

import io.github.egeozdemirr.corebank.generator.domain.GeneratedTraffic;
import io.github.egeozdemirr.corebank.generator.domain.GenerationSettings;
import io.github.egeozdemirr.corebank.generator.domain.TrafficGenerator;

/** Generates a run's traffic and writes it out. */
public final class SyntheticTrafficService {

    private final HolderNameSource holderNames;
    private final TrafficOutput output;
    private final TrafficGenerator generator = new TrafficGenerator();

    public SyntheticTrafficService(HolderNameSource holderNames, TrafficOutput output) {
        this.holderNames = holderNames;
        this.output = output;
    }

    public GeneratedTraffic run(GenerationSettings settings) {
        GeneratedTraffic traffic = generator.generate(settings, holderNames.forSeed(settings.seed()));
        output.write(traffic);
        return traffic;
    }
}
