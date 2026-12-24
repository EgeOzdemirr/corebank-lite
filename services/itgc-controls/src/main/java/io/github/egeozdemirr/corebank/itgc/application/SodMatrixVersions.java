package io.github.egeozdemirr.corebank.itgc.application;

import java.util.Optional;

/** Every version of the matrix the service has run with; append-only. */
public interface SodMatrixVersions {

    void addIfAbsent(SodMatrixVersion version);

    Optional<SodMatrixVersion> find(int version);
}
