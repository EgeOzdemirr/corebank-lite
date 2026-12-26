package io.github.egeozdemirr.corebank.audit.application.port;

import io.github.egeozdemirr.corebank.audit.domain.identity.CollectionPosition;
import io.github.egeozdemirr.corebank.audit.domain.identity.IdentityEventSource;
import java.util.Optional;

/** Keeps how far each list of the identity provider has been read. */
public interface CollectionPositions {

    Optional<CollectionPosition> find(IdentityEventSource source);

    void save(CollectionPosition position);
}
