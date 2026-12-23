package io.github.egeozdemirr.corebank.aml.infrastructure.evidence;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * @param applicationRevision the commit the running build was made from, which each pack's manifest names; "unknown"
 *                            where the deployment does not say
 */
@Validated
@ConfigurationProperties("corebank.aml.evidence")
record EvidenceProperties(@NotBlank String applicationRevision) {
}
