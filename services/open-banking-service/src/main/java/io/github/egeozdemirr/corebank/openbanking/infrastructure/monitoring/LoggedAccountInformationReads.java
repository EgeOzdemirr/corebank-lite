package io.github.egeozdemirr.corebank.openbanking.infrastructure.monitoring;

import io.github.egeozdemirr.corebank.openbanking.application.InformationRead;
import io.github.egeozdemirr.corebank.openbanking.application.port.AccountInformationReads;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The access record of account information (ADR-0026): one INFO line per read with the third party, the consent, the
 * account and the kind of resource, and the outcome; never an IBAN, an amount or anything else the answer held. The
 * request's correlation id comes with the log's context. The counter {@value #READS} has only the resource and the
 * outcome as tags, so no id reaches the metrics.
 */
@Component
class LoggedAccountInformationReads implements AccountInformationReads {

    static final String READS = "corebank.openbanking.reads";
    private static final String NO_ACCOUNT = "-";
    private static final Logger LOG = LoggerFactory.getLogger(LoggedAccountInformationReads.class);

    private final MeterRegistry registry;

    LoggedAccountInformationReads(MeterRegistry registry) {
        this.registry = registry;
    }

    @Override
    public void record(InformationRead read, String outcome) {
        LOG.info("Account information read: tpp={}, consentId={}, accountId={}, resource={}, outcome={}",
                read.tpp().value(), read.consent().value(),
                read.account().map(AccountId::value).map(Object::toString).orElse(NO_ACCOUNT), read.resource(),
                outcome);
        Counter.builder(READS)
                .description("Account information reads of third parties, by resource and outcome")
                .tag("resource", read.resource().name())
                .tag("outcome", outcome)
                .register(registry)
                .increment();
    }
}
