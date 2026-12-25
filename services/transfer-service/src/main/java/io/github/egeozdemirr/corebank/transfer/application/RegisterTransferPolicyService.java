package io.github.egeozdemirr.corebank.transfer.application;

import io.github.egeozdemirr.corebank.transfer.application.port.TransferPolicyVersions;
import io.github.egeozdemirr.corebank.transfer.domain.policy.TransferPolicy;
import io.github.egeozdemirr.corebank.transfer.domain.policy.TransferPolicyConflictException;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Puts the configured policy in force at start-up. Transfer events name the version that decided whether a transfer
 * needs a checker, so a version keeps its values for good: other values under a known version stop the start.
 */
@Service
public class RegisterTransferPolicyService {

    private final TransferPolicyVersions versions;
    private final Clock clock;

    public RegisterTransferPolicyService(TransferPolicyVersions versions, Clock clock) {
        this.versions = versions;
        this.clock = clock;
    }

    @Transactional
    public TransferPolicy register(TransferPolicy configured) {
        versions.addIfAbsent(configured.version(), configured.canonicalText(), clock.instant());
        if (!versions.contentOf(configured.version()).equals(configured.canonicalText())) {
            throw new TransferPolicyConflictException(configured.version());
        }
        return configured;
    }
}
