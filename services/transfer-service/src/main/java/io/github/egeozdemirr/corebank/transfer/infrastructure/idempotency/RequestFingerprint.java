package io.github.egeozdemirr.corebank.transfer.infrastructure.idempotency;

import io.github.egeozdemirr.corebank.transfer.infrastructure.crypto.KeyedHash;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * HMAC-SHA256 of method, path and body (ADR-0014). A JSON body is canonicalised first (fields sorted, no whitespace),
 * so the same request written differently counts as the same; anything else is hashed as sent. Keyed, because a
 * transfer request has few unknowns: the plain hash of one could be matched by trying candidate IBANs and amounts.
 */
final class RequestFingerprint {

    /** Separates the fields; a header value or path cannot contain a line break. */
    static final String SEPARATOR = "\n";
    /** Domain separation from the store key names hashed with the same key. */
    private static final String PURPOSE = "fingerprint" + SEPARATOR;

    private final KeyedHash hash;
    private final JsonMapper jsonMapper;

    RequestFingerprint(KeyedHash hash, JsonMapper jsonMapper) {
        this.hash = hash;
        this.jsonMapper = jsonMapper;
    }

    String of(String method, String path, byte[] body) {
        return hash.hexOf(PURPOSE + method + SEPARATOR + path + SEPARATOR + canonicalBody(body, jsonMapper));
    }

    private static String canonicalBody(byte[] body, JsonMapper jsonMapper) {
        if (body.length == 0) {
            return "";
        }
        try {
            return canonical(jsonMapper.readTree(body));
        } catch (JacksonException notJson) {
            return new String(body, StandardCharsets.UTF_8);
        }
    }

    private static String canonical(JsonNode node) {
        if (node.isObject()) {
            List<String> fields = new ArrayList<>();
            node.propertyNames().stream().sorted()
                    .forEach(name -> fields.add(quoted(name) + ":" + canonical(node.get(name))));
            return "{" + String.join(",", fields) + "}";
        }
        if (node.isArray()) {
            List<String> elements = new ArrayList<>();
            node.values().forEach(element -> elements.add(canonical(element)));
            return "[" + String.join(",", elements) + "]";
        }
        return node.toString();
    }

    private static String quoted(String name) {
        return JsonMapper.shared().writeValueAsString(name);
    }
}
