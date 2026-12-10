package io.github.egeozdemirr.corebank.transfer.infrastructure.context;

import java.util.UUID;
import java.util.regex.Pattern;

/**
 * The correlation id a caller sends (ADR-0019), over HTTP or gRPC. It is checked so that callers cannot inject
 * arbitrary text into logs and events; a missing or unsafe value is replaced by a new one.
 */
final class CorrelationIds {

    private static final Pattern SAFE_VALUE = Pattern.compile("^[A-Za-z0-9._:-]{1,64}$");

    private CorrelationIds() {
    }

    static String fromCaller(String sent) {
        if (sent == null || !SAFE_VALUE.matcher(sent).matches()) {
            return UUID.randomUUID().toString();
        }
        return sent;
    }
}
