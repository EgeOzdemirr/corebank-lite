package io.github.egeozdemirr.corebank.transfer.domain.reversal;

import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.transfer.domain.exception.ReversalWindowClosedException;
import io.github.egeozdemirr.corebank.transfer.domain.policy.ReversalWindow;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import java.time.Duration;
import java.util.Arrays;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class ReversalValuesTest {

    @Test
    void reversalStatus_allowsOnlyTheStepsOfTheStateMachine() {
        assertThat(ReversalStatus.PENDING_APPROVAL.canMoveTo(ReversalStatus.APPROVED)).isTrue();
        assertThat(ReversalStatus.PENDING_APPROVAL.canMoveTo(ReversalStatus.REJECTED)).isTrue();
        assertThat(ReversalStatus.PENDING_APPROVAL.canMoveTo(ReversalStatus.POSTED)).isFalse();
        assertThat(ReversalStatus.APPROVED.canMoveTo(ReversalStatus.POSTED)).isTrue();
        assertThat(ReversalStatus.APPROVED.canMoveTo(ReversalStatus.REJECTED)).isTrue();
        assertThat(ReversalStatus.APPROVED.canMoveTo(ReversalStatus.PENDING_APPROVAL)).isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = ReversalStatus.class, names = {"POSTED", "REJECTED"})
    void reversalStatus_finalStatusesLeadNowhereAndAreNotActive(ReversalStatus status) {
        assertThat(ReversalStatus.values()).noneMatch(status::canMoveTo);
        assertThat(status.isActive()).isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = ReversalStatus.class, names = {"PENDING_APPROVAL", "APPROVED"})
    void reversalStatus_underWay_isActive(ReversalStatus status) {
        assertThat(status.isActive()).isTrue();
    }

    /** The published reasonCode enum lists exactly these names (transfer-reversal-details.v1.json). */
    @Test
    void reversalReason_hasTheFiveCodesOfTheContract() {
        assertThat(Arrays.stream(ReversalReason.values()).map(Enum::name)).containsExactly(
                "DUPLICATE_TRANSFER", "WRONG_AMOUNT", "WRONG_BENEFICIARY", "FRAUD_SUSPECTED", "CUSTOMER_REQUEST");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "insufficient funds", "Rejected by Mehmet", "1CODE"})
    void reversalRejection_acceptsOnlyUpperCaseCodes(String code) {
        assertThatIllegalArgumentException().isThrownBy(() -> new ReversalRejection(code));
    }

    @Test
    void reversalRejection_showsItsCode() {
        assertThat(ReversalRejection.REJECTED_BY_CHECKER).hasToString("REJECTED_BY_CHECKER");
        assertThatNullPointerException().isThrownBy(() -> new ReversalRejection(null));
    }

    @Test
    void reversalId_isAUuid() {
        UUID value = UUID.randomUUID();

        assertThat(new ReversalId(value)).hasToString(value.toString());
        assertThat(ReversalId.newId()).isNotEqualTo(ReversalId.newId());
        assertThatNullPointerException().isThrownBy(() -> new ReversalId(null));
    }

    @Test
    void reversalWindow_mustBePositive() {
        assertThatIllegalArgumentException().isThrownBy(() -> new ReversalWindow(Duration.ZERO));
        assertThatIllegalArgumentException().isThrownBy(() -> new ReversalWindow(Duration.ofDays(-1)));
    }

    @Test
    void reversalWindow_includesItsLastInstant() {
        ReversalWindow window = new ReversalWindow(Duration.ofDays(30));
        TransferId transferId = TransferId.newId();

        window.requireOpen(transferId, NOW, NOW.plus(Duration.ofDays(30)));

        assertThatThrownBy(() -> window.requireOpen(transferId, NOW, NOW.plus(Duration.ofDays(30)).plusNanos(1)))
                .isInstanceOf(ReversalWindowClosedException.class);
    }

    @Test
    void reversalTimeline_startsWithTheRequestOnly() {
        ReversalTimeline timeline = ReversalTimeline.requestedAt(NOW);

        assertThat(timeline.approved()).isEmpty();
        assertThat(timeline.posted()).isEmpty();
        assertThat(timeline.rejected()).isEmpty();
        assertThatNullPointerException().isThrownBy(() -> ReversalTimeline.requestedAt(null));
    }
}
