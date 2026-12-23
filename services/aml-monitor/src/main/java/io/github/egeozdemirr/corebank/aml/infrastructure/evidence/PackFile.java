package io.github.egeozdemirr.corebank.aml.infrastructure.evidence;

import io.github.egeozdemirr.corebank.aml.domain.evidence.Sha256Digest;
import java.nio.charset.StandardCharsets;

/** One file of a pack. */
final class PackFile {

    private final String path;
    private final byte[] content;

    PackFile(String path, byte[] content) {
        this.path = path;
        this.content = content.clone();
    }

    static PackFile text(String path, String content) {
        return new PackFile(path, content.getBytes(StandardCharsets.UTF_8));
    }

    String path() {
        return path;
    }

    byte[] content() {
        return content.clone();
    }

    int size() {
        return content.length;
    }

    Sha256Digest digest() {
        return Sha256Digest.of(content);
    }
}
