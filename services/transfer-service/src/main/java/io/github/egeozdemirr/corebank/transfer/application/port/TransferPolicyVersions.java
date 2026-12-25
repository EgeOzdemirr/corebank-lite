package io.github.egeozdemirr.corebank.transfer.application.port;

import java.time.Instant;

/** Every version of the transfer policy that was ever in force, with its values; append-only. */
public interface TransferPolicyVersions {

    /** Registers the version, unless it is registered. */
    void addIfAbsent(int version, String content, Instant registeredAt);

    /** The values the version was registered with. */
    String contentOf(int version);
}
