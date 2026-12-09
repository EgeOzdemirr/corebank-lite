package io.github.egeozdemirr.corebank.openbanking.domain.consent;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class ConsentStatusTest {

    @Test
    void received_becomesAuthorisedRejectedOrExpired() {
        assertThat(nextOf(ConsentStatus.RECEIVED))
                .containsExactlyInAnyOrder(ConsentStatus.AUTHORISED, ConsentStatus.REJECTED, ConsentStatus.EXPIRED);
    }

    @Test
    void authorised_becomesRevokedOrExpired() {
        assertThat(nextOf(ConsentStatus.AUTHORISED))
                .containsExactlyInAnyOrder(ConsentStatus.REVOKED, ConsentStatus.EXPIRED);
    }

    @ParameterizedTest
    @EnumSource(value = ConsentStatus.class, names = {"REJECTED", "REVOKED", "EXPIRED"})
    void endStates_areFinal(ConsentStatus status) {
        assertThat(status.isFinal()).isTrue();
        assertThat(nextOf(status)).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = ConsentStatus.class, names = {"RECEIVED", "AUTHORISED"})
    void openStates_areNotFinal(ConsentStatus status) {
        assertThat(status.isFinal()).isFalse();
    }

    private static Set<ConsentStatus> nextOf(ConsentStatus status) {
        Set<ConsentStatus> next = EnumSet.noneOf(ConsentStatus.class);
        for (ConsentStatus candidate : ConsentStatus.values()) {
            if (status.canBecome(candidate)) {
                next.add(candidate);
            }
        }
        return next;
    }
}
