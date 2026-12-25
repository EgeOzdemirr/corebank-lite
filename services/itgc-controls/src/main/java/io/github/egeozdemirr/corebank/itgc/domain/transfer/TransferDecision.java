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
 * @param checkedBy empty for a transfer below the approval threshold, which nobody has to check
 */
public record TransferDecision(UUID eventId, Kind kind, UUID id, Instant happenedAt, String requestedBy,
                               Optional<String> checkedBy) {

    static final String SAME_PERSON = "MAKER_IS_CHECKER";
    static final String SAME_PERSON_REVERSED = "REVERSAL_REQUESTER_IS_CHECKER";
    static final String NOBODY_CHECKED = "REVERSAL_WITHOUT_CHECKER";
    private static final String NOBODY = "nobody";

    /** What took effect. */
    public enum Kind { TRANSFER, REVERSAL }

    public TransferDecision {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(happenedAt, "happenedAt");
        Objects.requireNonNull(requestedBy, "requestedBy");
        Objects.requireNonNull(checkedBy, "checkedBy");
    }

    /** By the event's id, under which the audit trail has it too. */
    Subject subject() {
        return new Subject(eventId.toString(), kind.name().toLowerCase(Locale.ROOT) + " " + id);
    }

    ExaminedItem asItem() {
        return new ExaminedItem(subject(), Map.of("requestedBy", requestedBy, "checkedBy", checkedBy.orElse(NOBODY),
                "happenedAt", happenedAt.toString()));
    }

    /** Every reversal needs a second person (ADR-0009); a transfer only from the approval threshold on. */
    List<Finding> breaches() {
        if (checkedBy.isEmpty()) {
            return kind == Kind.REVERSAL ? List.of(new Finding(NOBODY_CHECKED, subject(), requestedBy)) : List.of();
        }
        if (checkedBy.get().equals(requestedBy)) {
            return List.of(new Finding(kind == Kind.REVERSAL ? SAME_PERSON_REVERSED : SAME_PERSON, subject(),
                    requestedBy));
        }
        return List.of();
    }
}
