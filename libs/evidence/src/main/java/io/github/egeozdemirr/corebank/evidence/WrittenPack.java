package io.github.egeozdemirr.corebank.evidence;

/** A pack as one ZIP file, and the digest of its manifest, which stands for all of it. */
public final class WrittenPack {

    private final byte[] content;
    private final String manifestSha256;

    WrittenPack(byte[] content, String manifestSha256) {
        this.content = content.clone();
        this.manifestSha256 = manifestSha256;
    }

    public byte[] content() {
        return content.clone();
    }

    public String manifestSha256() {
        return manifestSha256;
    }
}
