package io.github.egeozdemirr.corebank.itgc.infrastructure.operations;

import io.github.egeozdemirr.corebank.itgc.application.AuditChain;
import io.github.egeozdemirr.corebank.itgc.domain.operations.AuditChainCheck;
import java.util.Optional;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

/** audit-service's check of its own chain (ADR-0011). Only the two answers it documents count. */
@Component
class GatewayAuditChain implements AuditChain {

    private static final ParameterizedTypeReference<Verification> VERIFICATION =
            new ParameterizedTypeReference<>() { };
    private static final String PATH = "/audit/verify";
    private static final String VALID = "VALID";
    private static final String BROKEN = "BROKEN";

    private final GatewayReader gateway;

    GatewayAuditChain(GatewayReader gateway) {
        this.gateway = gateway;
    }

    @Override
    public AuditChainCheck verify() {
        Verification answer = gateway.read(VERIFICATION, PATH);
        if (VALID.equals(answer.status()) && answer.verifiedRecords() != null) {
            return new AuditChainCheck(answer.verifiedRecords(), Optional.empty());
        }
        if (BROKEN.equals(answer.status()) && answer.namesTheBreak()) {
            return new AuditChainCheck(answer.verifiedRecords(), Optional.of(
                    new AuditChainCheck.Break(answer.firstBrokenSequenceNumber(), answer.breakReason())));
        }
        throw GatewayReader.unexpectedAnswer();
    }

    private record Verification(String status, Long verifiedRecords, Long firstBrokenSequenceNumber,
                                String breakReason) {

        boolean namesTheBreak() {
            return verifiedRecords != null && firstBrokenSequenceNumber != null && breakReason != null;
        }
    }
}
