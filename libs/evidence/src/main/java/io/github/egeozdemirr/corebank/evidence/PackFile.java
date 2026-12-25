package io.github.egeozdemirr.corebank.evidence;

import java.nio.charset.StandardCharsets;

/** One file of a pack. */
public final class PackFile {

    private final String path;
    private final byte[] content;

    public PackFile(String path, byte[] content) {
        this.path = path;
        this.content = content.clone();
    }

    public static PackFile text(String path, String content) {
        return new PackFile(path, content.getBytes(StandardCharsets.UTF_8));
    }

    public String path() {
        return path;
    }

    public byte[] content() {
        return content.clone();
    }

    public int size() {
        return content.length;
    }

    public String sha256() {
        return Sha256.hexOf(content);
    }
}
