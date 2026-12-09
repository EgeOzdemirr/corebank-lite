package io.github.egeozdemirr.corebank.openbanking.application.port;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.Consent;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import java.util.Optional;

public interface ConsentReader {

    Optional<Consent> findById(ConsentId id);
}
