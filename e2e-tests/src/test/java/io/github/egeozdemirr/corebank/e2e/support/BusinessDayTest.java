package io.github.egeozdemirr.corebank.e2e.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** When a test may start a transfer that it approves later; needs no container. */
class BusinessDayTest {

    /** UTC+3 without daylight saving: its business day changes at 21:00 UTC. */
    private static final ZoneId ISTANBUL = ZoneId.of("Europe/Istanbul");
    private static final Path TRANSFER_SERVICE_SETTINGS =
            Path.of("..", "services", "transfer-service", "src", "main", "resources", "application.yml");

    @TempDir
    private Path directory;

    @ParameterizedTest(name = "{0}: {1}")
    @CsvSource({
        "2026-12-22T12:00:00Z, true",
        "2026-12-22T20:56:00Z, true",
        "2026-12-22T20:56:00.001Z, false",
        // The failed run: requested at about 23:59 in Istanbul, approved at 00:00:00.576.
        "2026-12-22T20:59:00Z, false",
        "2026-12-22T20:59:59.999Z, false",
        "2026-12-22T21:00:00Z, false",
        "2026-12-22T21:00:04.999Z, false",
        "2026-12-22T21:00:05Z, true",
        "2026-12-23T00:00:00Z, true"
    })
    void hasRoom_exceptAroundTheEndOfTheBusinessDay(Instant now, boolean expected) {
        assertThat(at(now, ISTANBUL).hasRoomForOneTest()).isEqualTo(expected);
    }

    @Test
    void theDayChangesInTheConfiguredZone_notInUtc() {
        Instant beforeMidnightUtc = Instant.parse("2026-12-22T23:59:00Z");

        assertThat(at(beforeMidnightUtc, ZoneOffset.UTC).hasRoomForOneTest()).isFalse();
        assertThat(at(beforeMidnightUtc, ISTANBUL).hasRoomForOneTest()).isTrue();
    }

    @Test
    void zone_isReadFromTheSettings() throws IOException {
        Path settings = settings("""
                corebank:
                  transfer:
                    policy:
                      # The business-zone of the bank.
                      business-zone: Asia/Tokyo
                """);

        assertThat(BusinessDay.zoneIn(settings)).isEqualTo(ZoneId.of("Asia/Tokyo"));
    }

    @Test
    void zone_isFoundInTransferServicesOwnSettings() {
        assertThat(BusinessDay.zoneIn(TRANSFER_SERVICE_SETTINGS)).isNotNull();
    }

    @Test
    void settingsWithoutTheZone_areRefused() throws IOException {
        Path settings = settings("corebank:\n  transfer:\n    policy: {}\n");

        assertThatThrownBy(() -> BusinessDay.zoneIn(settings)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("business-zone");
    }

    private static BusinessDay at(Instant now, ZoneId zone) {
        return new BusinessDay(zone, Clock.fixed(now, ZoneOffset.UTC));
    }

    private Path settings(String content) throws IOException {
        return Files.writeString(directory.resolve("application.yml"), content);
    }
}
