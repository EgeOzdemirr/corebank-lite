package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.sod.SodMatrix;
import io.github.egeozdemirr.corebank.itgc.domain.sod.SodMatrixConflictException;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Puts the configured matrix in force at start-up. A finding names the version it was made with, so a registered
 * version keeps its content for good: one configured with another content stops the start (ADR-0033).
 */
@Service
public class RegisterSodMatrixService {

    private final SodMatrixVersions versions;
    private final Clock clock;

    public RegisterSodMatrixService(SodMatrixVersions versions, Clock clock) {
        this.versions = versions;
        this.clock = clock;
    }

    @Transactional
    public SodMatrixInForce register(SodMatrix configured) {
        versions.addIfAbsent(SodMatrixVersion.of(configured, clock.instant()));
        SodMatrixVersion registered = versions.find(configured.version()).orElseThrow(() ->
                new IllegalStateException("matrix v" + configured.version() + " was not registered"));
        if (!registered.content().equals(configured.canonicalText())) {
            throw new SodMatrixConflictException(configured.version());
        }
        return new SodMatrixInForce(configured, registered.registeredAt());
    }
}
