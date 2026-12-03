package io.github.egeozdemirr.corebank.transfer.infrastructure.idempotency;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * SHA-256 of method, path and body. A JSON body is canonicalised first (fields sorted, no whitespace), so the same
 * request written differently counts as the same; anything else is hashed as sent.
 */
final class RequestFingerprint {

    private static final String SEPARATOR = "\n";

    private RequestFingerprint() {
    }

    static String of(String method, String path, byte[] body, JsonMapper jsonMapper) {
        String content = method + SEPARATOR + path + SEPARATOR + canonicalBody(body, jsonMapper);
        return HexFormat.of().formatHex(sha256(content.getBytes(StandardCharsets.UTF_8)));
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

    private static byte[] sha256(byte[] content) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(content);
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException("Every Java runtime provides SHA-256", missing);
        }
    }
}
