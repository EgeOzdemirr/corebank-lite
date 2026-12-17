package io.github.egeozdemirr.corebank.aml.domain.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MonitoredEventTest {

    private static final EventId EVENT_ID = new EventId(UUID.randomUUID());
    private static final Instant OCCURRED_AT = Instant.parse("2026-12-17T09:15:30Z");

    @Test
    void everyPartIsRequired() {
        assertThatNullPointerException().isThrownBy(() -> new EventId(null));
        assertThatNullPointerException().isThrownBy(() -> new MonitoredEvent(null, "TransferPosted", OCCURRED_AT));
        assertThatNullPointerException().isThrownBy(() -> new MonitoredEvent(EVENT_ID, null, OCCURRED_AT));
        assertThatNullPointerException().isThrownBy(() -> new MonitoredEvent(EVENT_ID, "TransferPosted", null));
    }

    @Test
    void eventId_printsAsTheUuid() {
        UUID value = UUID.randomUUID();

        assertThat(new EventId(value)).hasToString(value.toString());
    }
}
