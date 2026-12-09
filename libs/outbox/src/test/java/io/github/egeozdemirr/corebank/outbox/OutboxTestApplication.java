package io.github.egeozdemirr.corebank.outbox;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import java.time.Clock;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

/** What a service gives the outbox, in its simplest form: no encryption, jobs recorded in memory, no tracing. */
@SpringBootApplication
class OutboxTestApplication {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    RowBoundCodec outboxPayloadCodec() {
        return new RowBoundCodec();
    }

    @Bean
    RecordingOutboxJobs outboxJobs() {
        return new RecordingOutboxJobs();
    }

    @Bean
    MeterRegistry meterRegistry() {
        return new SimpleMeterRegistry();
    }

    @Bean
    Tracer tracer() {
        return Tracer.NOOP;
    }

    @Bean
    Propagator propagator() {
        return Propagator.NOOP;
    }
}
