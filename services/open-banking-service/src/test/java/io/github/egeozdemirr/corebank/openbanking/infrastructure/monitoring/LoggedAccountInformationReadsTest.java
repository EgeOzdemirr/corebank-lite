package io.github.egeozdemirr.corebank.openbanking.infrastructure.monitoring;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.openbanking.application.InformationRead;
import io.github.egeozdemirr.corebank.openbanking.application.InformationResource;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.TppClientId;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** The access record of account information (ADR-0026): ids and the kind of resource; no id in the metrics. */
@ExtendWith(OutputCaptureExtension.class)
class LoggedAccountInformationReadsTest {

    private static final TppClientId TPP = new TppClientId("synthetic-tpp");

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final LoggedAccountInformationReads reads = new LoggedAccountInformationReads(registry);

    @Test
    void read_isLoggedWithIdsAndResourceOnly(CapturedOutput output) {
        ConsentId consent = new ConsentId(UUID.randomUUID());
        AccountId account = new AccountId(UUID.randomUUID());

        reads.record(new InformationRead(TPP, consent, Optional.of(account), InformationResource.BALANCE),
                InformationRead.SERVED);

        assertThat(output.getOut()).contains("Account information read", "tpp=synthetic-tpp",
                "consentId=" + consent.value(), "accountId=" + account.value(), "resource=BALANCE",
                "outcome=SERVED");
    }

    @Test
    void accountList_namesNoAccount(CapturedOutput output) {
        reads.record(new InformationRead(TPP, new ConsentId(UUID.randomUUID()), Optional.empty(),
                InformationResource.ACCOUNTS), "CONSENT_NOT_VALID");

        assertThat(output.getOut()).contains("accountId=-", "resource=ACCOUNTS", "outcome=CONSENT_NOT_VALID");
    }

    @Test
    void counter_isTaggedByResourceAndOutcomeOnly() {
        InformationRead read = new InformationRead(TPP, new ConsentId(UUID.randomUUID()),
                Optional.of(new AccountId(UUID.randomUUID())), InformationResource.TRANSACTIONS);

        reads.record(read, InformationRead.SERVED);
        reads.record(read, InformationRead.SERVED);

        Meter counter = registry.get(LoggedAccountInformationReads.READS).meter();
        assertThat(registry.get(LoggedAccountInformationReads.READS).tag("resource", "TRANSACTIONS")
                .tag("outcome", InformationRead.SERVED).counter().count()).isEqualTo(2);
        assertThat(counter.getId().getTags()).extracting(Tag::getKey).containsExactlyInAnyOrder("resource",
                "outcome");
    }
}
