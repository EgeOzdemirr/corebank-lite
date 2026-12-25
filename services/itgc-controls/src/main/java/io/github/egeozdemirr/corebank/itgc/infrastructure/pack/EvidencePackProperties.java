package io.github.egeozdemirr.corebank.itgc.infrastructure.pack;

import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The evidence packs of the audit period (ADR-0034).
 *
 * @param applicationRevision the commit the running build was made from, which each pack's manifest names; "unknown"
 *                            where the deployment does not say
 * @param keyRetention        how long a pack's key is kept; the database refuses to delete one earlier than its own
 *                            period says
 */
@ConfigurationProperties("corebank.itgc.evidence-packs")
record EvidencePackProperties(String applicationRevision, Duration keyRetention) {

    EvidencePackProperties {
        Objects.requireNonNull(keyRetention, "keyRetention");
        if (applicationRevision == null || applicationRevision.isBlank()) {
            throw new IllegalArgumentException("the packs' manifests name the revision; say \"unknown\" if it is not");
        }
    }
}
