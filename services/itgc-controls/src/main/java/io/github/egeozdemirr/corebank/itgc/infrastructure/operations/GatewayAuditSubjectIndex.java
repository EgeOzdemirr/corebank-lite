package io.github.egeozdemirr.corebank.itgc.infrastructure.operations;

import io.github.egeozdemirr.corebank.itgc.application.AuditSubjectIndex;
import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.domain.operations.AuditIndexCheck;
import io.github.egeozdemirr.corebank.itgc.domain.operations.AuditIndexCheck.Deviation;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

/** audit-service's comparison of its index with its chain (ADR-0039). Only the answers it documents count. */
@Component
class GatewayAuditSubjectIndex implements AuditSubjectIndex {

    private static final ParameterizedTypeReference<Verification> VERIFICATION =
            new ParameterizedTypeReference<>() { };
    private static final String PATH = "/audit/subjects/verify";
    private static final String MATCHES = "MATCHES";
    private static final String DIFFERS = "DIFFERS";
    private static final String NOT_BUILT = "NOT_BUILT";

    private final GatewayReader gateway;

    GatewayAuditSubjectIndex(GatewayReader gateway) {
        this.gateway = gateway;
    }

    @Override
    public AuditIndexCheck verify() {
        Verification answer = gateway.read(VERIFICATION, PATH);
        if (NOT_BUILT.equals(answer.status())) {
            throw new SourceUnavailableException(UnavailableReason.NOT_RECORDED);
        }
        if (!answer.isComplete() || !answer.agreesWithItsStatus()) {
            throw GatewayReader.unexpectedAnswer();
        }
        return new AuditIndexCheck(answer.checkedRecords(), answer.missing().asDeviation(),
                answer.unfounded().asDeviation(), answer.unreadable().asDeviation(),
                answer.erased().stream().collect(Collectors.toMap(Erased::keyId, Erased::records, Long::sum)));
    }

    private record Verification(String status, Long checkedRecords, Count missing, Count unfounded, Count unreadable,
                                List<Erased> erased) {

        boolean isComplete() {
            return checkedRecords != null && erased != null && erased.stream().allMatch(Erased::isComplete)
                    && Stream.of(missing, unfounded, unreadable).allMatch(count -> count != null && count.isComplete());
        }

        boolean agreesWithItsStatus() {
            return Objects.equals(status, missing.count() + unfounded.count() == 0 ? MATCHES : DIFFERS);
        }
    }

    private record Count(Long count, Long firstSequenceNumber) {

        /** Nothing to name if there is nothing; otherwise the first record has to be named. */
        boolean isComplete() {
            return count != null && (count == 0 || firstSequenceNumber != null);
        }

        Deviation asDeviation() {
            return count == 0 ? Deviation.NONE : new Deviation(count, firstSequenceNumber);
        }
    }

    private record Erased(Integer keyId, Long records) {

        boolean isComplete() {
            return keyId != null && records != null;
        }
    }
}
