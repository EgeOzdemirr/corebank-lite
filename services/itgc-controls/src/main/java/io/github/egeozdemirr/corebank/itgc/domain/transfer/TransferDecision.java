package io.github.egeozdemirr.corebank.itgc.domain.transfer;

import io.github.egeozdemirr.corebank.itgc.domain.control.ExaminedItem;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Who asked for a transfer or a reversal that took effect, and who checked it. Never whose money it was or how much.
 *
 * @param id        the transfer, or the reversal
 * @param checkedBy empty if nobody checked it, as is right for a transfer up to the approval threshold
 * @param approval  whether somebody had to; a reversal always needs a second person, whatever it says
 */
public record TransferDecision(UUID eventId, Kind kind, UUID id, Instant happenedAt, String requestedBy,
                               Optional<String> checkedBy, Approval approval) {

    static final String SAME_PERSON = "MAKER_IS_CHECKER";
    static final String SAME_PERSON_REVERSED = "REVERSAL_REQUESTER_IS_CHECKER";
    static final String REQUIRED_CHECK_MISSING = "TRANSFER_WITHOUT_REQUIRED_CHECKER";
    static final String NOBODY_CHECKED = "REVERSAL_WITHOUT_CHECKER";
    private static final String NOBODY = "nobody";
    private static final String NOT_SAID = "not said";

    /** What took effect. */
    public enum Kind { TRANSFER, REVERSAL }

    /**
     * What the transfer's own service decided when it was requested. The amount stays there.
     *
     * @param required      empty if the event does not say, as those from before the field: never the same as no
     * @param policyVersion the thresholds it was decided with
     */
    public record Approval(Optional<Boolean> required, Optional<Integer> policyVersion) {

        public static final Approval NOT_SAID = new Approval(Optional.empty(), Optional.empty());

        public Approval {
            Objects.requireNonNull(required, "required");
            Objects.requireNonNull(policyVersion, "policyVersion");
        }
    }

    public TransferDecision {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(happenedAt, "happenedAt");
        Objects.requireNonNull(requestedBy, "requestedBy");
        Objects.requireNonNull(checkedBy, "checkedBy");
        Objects.requireNonNull(approval, "approval");
    }

    /** By the event's id, under which the audit trail has it too. */
    Subject subject() {
        return new Subject(eventId.toString(), kind.name().toLowerCase(Locale.ROOT) + " " + id);
    }

    ExaminedItem asItem() {
        return new ExaminedItem(subject(), Map.of("requestedBy", requestedBy, "checkedBy", checkedBy.orElse(NOBODY),
                "approvalRequired", approval.required().map(String::valueOf).orElse(NOT_SAID),
                "happenedAt", happenedAt.toString()));
    }

    /** Every reversal needs a second person (ADR-0009); a transfer only from the approval threshold on. */
    List<Finding> breaches() {
        if (checkedBy.isEmpty()) {
            return uncheckedAlthoughNeeded().map(code -> new Finding(code, subject(), requestedBy)).stream().toList();
        }
        if (checkedBy.get().equals(requestedBy)) {
            return List.of(new Finding(kind == Kind.REVERSAL ? SAME_PERSON_REVERSED : SAME_PERSON, subject(),
                    requestedBy));
        }
        return List.of();
    }

    /** Nobody checked it and the event does not say whether somebody had to: neither a breach nor clean. */
    boolean leavesApprovalOpen() {
        return kind == Kind.TRANSFER && checkedBy.isEmpty() && approval.required().isEmpty();
    }

    private Optional<String> uncheckedAlthoughNeeded() {
        if (kind == Kind.REVERSAL) {
            return Optional.of(NOBODY_CHECKED);
        }
        return approval.required().filter(required -> required).map(required -> REQUIRED_CHECK_MISSING);
    }
}
