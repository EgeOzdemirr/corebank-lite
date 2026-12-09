package io.github.egeozdemirr.corebank.openbanking.application;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.Consent;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentRequest;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentRules;
import java.time.Clock;
import org.springframework.stereotype.Service;

/**
 * A third party asks a customer for a consent (ADR-0026). It is received and waits for the customer's answer; whether
 * the accounts are the customer's is checked when the customer authorises it, so the third party learns nothing about
 * the customer's accounts from this request. No event: nothing is granted yet.
 */
@Service
public class RequestConsentService {

    private final ConsentRecorder recorder;
    private final ConsentRules rules;
    private final Clock clock;

    public RequestConsentService(ConsentRecorder recorder, ConsentRules rules, Clock clock) {
        this.recorder = recorder;
        this.rules = rules;
        this.clock = clock;
    }

    public Consent request(RequestConsentCommand command) {
        Consent consent = Consent.receive(ConsentId.newId(), ConsentRequest.of(command.customer(), command.tpp(),
                command.scopes(), command.accounts(), command.validUntil()), rules, clock.instant());
        recorder.add(consent);
        return consent;
    }
}
