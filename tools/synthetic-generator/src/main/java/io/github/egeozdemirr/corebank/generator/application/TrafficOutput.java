package io.github.egeozdemirr.corebank.generator.application;

import io.github.egeozdemirr.corebank.generator.domain.GeneratedTraffic;

/** Where a run's events and labels go: files, or Kafka and a labels file. */
public interface TrafficOutput {

    void write(GeneratedTraffic traffic);
}
