package io.github.egeozdemirr.corebank.audit.api.messaging;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.util.Arrays;
import org.springframework.stereotype.Component;

/**
 * The topics the audit trail listens to: every topic of the event catalog. A topic added to the catalog is audited
 * without a change here.
 */
@Component(AuditedTopics.BEAN_NAME)
public class AuditedTopics {

    static final String BEAN_NAME = "auditedTopics";

    public String[] names() {
        return Arrays.stream(EventCatalog.values()).map(EventCatalog::topic).toArray(String[]::new);
    }
}
