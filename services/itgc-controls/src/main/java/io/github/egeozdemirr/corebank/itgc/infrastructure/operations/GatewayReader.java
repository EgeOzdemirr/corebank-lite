package io.github.egeozdemirr.corebank.itgc.infrastructure.operations;

import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.infrastructure.source.SourceReader;
import org.springframework.core.ParameterizedTypeReference;

/** Reads what a service must always have an answer to: a path that is not there is no empty result. */
record GatewayReader(SourceReader source) {

    <T> T read(ParameterizedTypeReference<T> type, String path, Object... variables) {
        return source.read(type, path, variables).orElseThrow(GatewayReader::unexpectedAnswer);
    }

    /** For an answer this service does not understand, or that contradicts itself. */
    static SourceUnavailableException unexpectedAnswer() {
        return new SourceUnavailableException(UnavailableReason.UNEXPECTED_ANSWER);
    }
}
