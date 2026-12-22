package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsAlert;
import org.apache.kafka.common.serialization.Serde;
import org.apache.kafka.common.serialization.Serdes;
import tools.jackson.databind.json.JsonMapper;

/**
 * The JSON form of a match on its way to the whitelist (ADR-0031), on an internal topic: the records' own components,
 * which hold ids, amounts, times and the similarity only. Written by this service for itself and read within moments,
 * so what cannot be read is a bug that fails the thread; a test pins the form, because a renamed component would leave
 * the matches of a running update unreadable.
 */
final class SanctionsAlertJson {

    private final JsonMapper jsonMapper;

    SanctionsAlertJson(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    Serde<SanctionsAlert> serde() {
        return Serdes.serdeFrom((topic, alert) -> jsonMapper.writeValueAsBytes(alert),
                (topic, bytes) -> jsonMapper.readValue(bytes, SanctionsAlert.class));
    }
}
