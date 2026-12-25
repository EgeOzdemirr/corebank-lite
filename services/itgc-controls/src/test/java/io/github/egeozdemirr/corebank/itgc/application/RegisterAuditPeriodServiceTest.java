package io.github.egeozdemirr.corebank.itgc.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.itgc.domain.control.AuditPeriod;
import io.github.egeozdemirr.corebank.itgc.domain.control.AuditPeriodConflictException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** A period's start decides what counts, so nobody moves it without a new version. */
class RegisterAuditPeriodServiceTest {

    private static final LocalDate START = LocalDate.parse("2026-12-09");

    private final InMemoryVersions versions = new InMemoryVersions();
    private final RegisterAuditPeriodService service = new RegisterAuditPeriodService(versions,
            Clock.fixed(Instant.parse("2026-12-25T09:00:00Z"), ZoneOffset.UTC));

    @Test
    void thePeriodIsRegisteredOnce_andKept() {
        AuditPeriod period = period(1, START);

        assertThat(service.register(period)).isEqualTo(period);
        assertThat(service.register(period)).isEqualTo(period);
        assertThat(versions.byVersion).containsOnly(Map.entry(1, period));
    }

    @Test
    void aStartMovedUnderTheSameVersion_isRefused() {
        service.register(period(1, START));
        AuditPeriod moved = period(1, START.plusDays(1));

        assertThatThrownBy(() -> service.register(moved)).isInstanceOf(AuditPeriodConflictException.class)
                .hasMessageContaining("v1");
        assertThat(service.register(period(2, START.plusDays(1))).version()).isEqualTo(2);
    }

    /** Everything would be before it, and no control would have anything left to judge. */
    @Test
    void aPeriodThatHasNotStarted_isRefused() {
        AuditPeriod tomorrow = period(1, LocalDate.parse("2026-12-26"));

        assertThatThrownBy(() -> service.register(tomorrow)).isInstanceOf(IllegalArgumentException.class);
        assertThat(versions.byVersion).isEmpty();
    }

    private static AuditPeriod period(int version, LocalDate startsOn) {
        return new AuditPeriod(version, startsOn, ZoneId.of("Europe/Istanbul"), "why");
    }

    private static final class InMemoryVersions implements AuditPeriodVersions {

        private final Map<Integer, AuditPeriod> byVersion = new HashMap<>();

        @Override
        public void addIfAbsent(AuditPeriod period, Instant registeredAt) {
            byVersion.putIfAbsent(period.version(), period);
        }

        @Override
        public Optional<AuditPeriod> find(int version) {
            return Optional.ofNullable(byVersion.get(version));
        }
    }
}
