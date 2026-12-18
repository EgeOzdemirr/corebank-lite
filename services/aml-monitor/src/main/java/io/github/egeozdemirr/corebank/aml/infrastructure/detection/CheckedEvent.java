package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.domain.detection.MonitoredEvent;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/** The outcome of the envelope check: an event to monitor, or a message for the dead-letter topic. */
sealed interface CheckedEvent {

    /** The accepted event, if this is one; a stream of these continues to detection. */
    default List<MonitoredEvent> accepted() {
        return this instanceof Accepted accepted ? List.of(accepted.event()) : List.of();
    }

    /** The refused message, if this is one; a stream of these goes to the dead-letter topic. */
    default List<Refused> refused() {
        return this instanceof Refused refused ? List.of(refused) : List.of();
    }

    record Accepted(MonitoredEvent event) implements CheckedEvent {
    }

    /**
     * The message as it arrived, kept byte for byte so that it can be republished unchanged (ADR-0010); a message
     * without a value stays without one. The error type and reason name the violated rule, never a value.
     */
    @SuppressWarnings("PMD.NullAssignment")
    record Refused(byte[] message, String errorType, String reason) implements CheckedEvent {

        public Refused {
            message = message == null ? null : message.clone();
        }

        @Override
        public byte[] message() {
            return message == null ? null : message.clone();
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Refused refused && Arrays.equals(message, refused.message)
                    && Objects.equals(errorType, refused.errorType) && Objects.equals(reason, refused.reason);
        }

        @Override
        public int hashCode() {
            return Objects.hash(Arrays.hashCode(message), errorType, reason);
        }

        /** Names the message's size only: its content may hold personal data and never reaches a log. */
        @Override
        public String toString() {
            String size = message == null ? "none" : message.length + " bytes";
            return "Refused[message=" + size + ", errorType=" + errorType + ", reason=" + reason + "]";
        }
    }
}
