package io.github.egeozdemirr.corebank.itgc.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.itgc.domain.sod.RoleConflict;
import io.github.egeozdemirr.corebank.itgc.domain.sod.RoleName;
import io.github.egeozdemirr.corebank.itgc.domain.sod.SodMatrix;
import io.github.egeozdemirr.corebank.itgc.domain.sod.SodMatrixConflictException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** A version of the matrix is registered once and keeps its content for good. */
class RegisterSodMatrixServiceTest {

    private static final Instant FIRST_START = Instant.parse("2026-12-24T09:00:00Z");
    private static final SodMatrix MATRIX = matrix(1, "whoever requests would approve");

    private final InMemoryVersions versions = new InMemoryVersions();

    @Test
    void aNewVersionIsRegisteredNow() {
        assertThat(startedAt(FIRST_START).register(MATRIX)).isEqualTo(new SodMatrixInForce(MATRIX, FIRST_START));
    }

    @Test
    void aLaterStartKeepsTheFirstRegistration() {
        startedAt(FIRST_START).register(MATRIX);

        SodMatrixInForce later = startedAt(FIRST_START.plus(Duration.ofDays(1))).register(MATRIX);

        assertThat(later.registeredAt()).isEqualTo(FIRST_START);
    }

    @Test
    void aChangedMatrixUnderTheSameVersion_isRefused() {
        RegisterSodMatrixService service = startedAt(FIRST_START);
        service.register(MATRIX);
        SodMatrix changed = matrix(1, "another reason");

        assertThatThrownBy(() -> service.register(changed)).isInstanceOf(SodMatrixConflictException.class)
                .hasMessageContaining("v1");
        assertThat(service.register(matrix(2, "another reason")).matrix().version()).isEqualTo(2);
    }

    private RegisterSodMatrixService startedAt(Instant now) {
        return new RegisterSodMatrixService(versions, Clock.fixed(now, ZoneOffset.UTC));
    }

    private static SodMatrix matrix(int version, String reason) {
        return new SodMatrix(version, List.of(new RoleConflict(
                List.of(new RoleName("TRANSFER_CREATE"), new RoleName("TRANSFER_APPROVE")), reason)), List.of());
    }

    private static final class InMemoryVersions implements SodMatrixVersions {

        private final Map<Integer, SodMatrixVersion> byVersion = new HashMap<>();

        @Override
        public void addIfAbsent(SodMatrixVersion version) {
            byVersion.putIfAbsent(version.version(), version);
        }

        @Override
        public Optional<SodMatrixVersion> find(int version) {
            return Optional.ofNullable(byVersion.get(version));
        }
    }
}
