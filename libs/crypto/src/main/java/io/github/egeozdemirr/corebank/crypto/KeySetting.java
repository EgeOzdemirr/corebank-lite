package io.github.egeozdemirr.corebank.crypto;

/**
 * A configured key setting: its name as messages show it, e.g. {@code corebank.crypto.field-keys (ACCOUNT_PII_KEYS)},
 * and its value, which is key material.
 *
 * @param name  the setting's name, never secret
 * @param value base64 key material, or a comma-separated {@code id:base64} list; may be missing
 */
public record KeySetting(String name, String value) {

    /** Key material must not reach a log or an exception through a generated toString. */
    @Override
    public String toString() {
        return "KeySetting[" + name + ", value redacted]";
    }
}
