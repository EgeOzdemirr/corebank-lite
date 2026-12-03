package io.github.egeozdemirr.corebank.transfer.infrastructure.idempotency;

import java.util.Arrays;
import java.util.Map;
import java.util.Objects;

/** The response of the first request, replayed to every repetition of it. */
record StoredResponse(int status, Map<String, String> headers, byte[] body) {

    StoredResponse {
        headers = Map.copyOf(Objects.requireNonNull(headers, "headers"));
        body = Objects.requireNonNull(body, "body").clone();
    }

    @Override
    public byte[] body() {
        return body.clone();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof StoredResponse response && status == response.status
                && headers.equals(response.headers) && Arrays.equals(body, response.body);
    }

    @Override
    public int hashCode() {
        return Objects.hash(status, headers, Arrays.hashCode(body));
    }

    @Override
    public String toString() {
        return "StoredResponse[status=" + status + ", headers=" + headers.keySet() + ", body=" + body.length
                + " bytes]";
    }
}
