package io.github.egeozdemirr.corebank.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The factories hand every call to the service's functions, unchanged. */
class OutboxPortFactoriesTest {

    private static final UUID EVENT_ID = UUID.fromString("0b6f4c4e-8a51-4d0e-9a1b-2f3c4d5e6f70");

    @Test
    void codec_encodesAndDecodesWithTheGivenFunctionsForTheEvent() {
        List<UUID> boundTo = new ArrayList<>();
        OutboxPayloadCodec codec = OutboxPayloadCodec.of(
                (message, eventId) -> {
                    boundTo.add(eventId);
                    return message.getBytes(StandardCharsets.UTF_8);
                },
                (stored, eventId) -> {
                    boundTo.add(eventId);
                    return new String(stored, StandardCharsets.UTF_8);
                });

        assertThat(codec.decode(codec.encode("message", EVENT_ID), EVENT_ID)).isEqualTo("message");
        assertThat(boundTo).containsExactly(EVENT_ID, EVENT_ID);
    }

    @Test
    void jobs_checkAndRunWithTheGivenFunctions() {
        List<String> calls = new ArrayList<>();
        OutboxJobs jobs = OutboxJobs.of(job -> calls.add("monitored " + job),
                (job, work) -> calls.add(job + (work.getAsBoolean() ? " succeeded" : " failed")));

        jobs.requireMonitored(OutboxRelay.JOB_NAME);
        jobs.run(OutboxRelay.JOB_NAME, () -> false);
        jobs.run(OutboxCleanup.JOB_NAME, () -> true);

        assertThat(calls).containsExactly("monitored outbox-relay", "outbox-relay failed", "outbox-cleanup succeeded");
    }

    @Test
    void factories_needEveryFunction() {
        assertThatThrownBy(() -> OutboxJobs.of(null, (job, work) -> { })).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> OutboxPayloadCodec.of((message, eventId) -> new byte[0], null))
                .isInstanceOf(NullPointerException.class);
    }
}
