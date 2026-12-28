package io.github.egeozdemirr.corebank.audit.api;

import io.github.egeozdemirr.corebank.audit.domain.subject.Deviation;
import io.github.egeozdemirr.corebank.audit.domain.subject.SubjectIndexVerification;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Map;

/** Result of comparing the index by subject with the chain; until there is an index it holds a status only. */
public record SubjectIndexVerificationResponse(
        @Schema(description = "MATCHES, DIFFERS or NOT_BUILT; about the index only, not about unreadable messages")
        String status,
        @Schema(nullable = true) Integer generation,
        @Schema(description = "Records of the chain that were read", nullable = true) Long checkedRecords,
        @Schema(description = "Entries the index lacks: a search would not find the record", nullable = true)
        Count missing,
        @Schema(description = "Entries of the index the chain gives no reason for", nullable = true) Count unfounded,
        @Schema(description = "Records whose message cannot be read, and nothing on record says why", nullable = true)
        Count unreadable,
        @Schema(description = "Records erased with a key whose destruction is on record")
        List<Erased> erased) {

    static final String MATCHES = "MATCHES";
    static final String DIFFERS = "DIFFERS";
    static final String NOT_BUILT = "NOT_BUILT";

    public SubjectIndexVerificationResponse {
        erased = List.copyOf(erased);
    }

    /** @param firstSequenceNumber the first record it is about; null if the count is 0 */
    public record Count(long count, @Schema(nullable = true) Long firstSequenceNumber) {

        static Count of(Deviation deviation) {
            return new Count(deviation.count(),
                    deviation.firstRecord().isPresent() ? deviation.firstRecord().getAsLong() : null);
        }
    }

    /** @param keyId the id of the destroyed key, which opens nothing */
    public record Erased(int keyId, long records) {
    }

    static SubjectIndexVerificationResponse notBuilt() {
        return new SubjectIndexVerificationResponse(NOT_BUILT, null, null, null, null, null, List.of());
    }

    static SubjectIndexVerificationResponse from(SubjectIndexVerification verification) {
        return new SubjectIndexVerificationResponse(verification.indexMatches() ? MATCHES : DIFFERS,
                verification.generation(), verification.checkedRecords(), Count.of(verification.missing()),
                Count.of(verification.unfounded()), Count.of(verification.unreadable()),
                verification.erased().entrySet().stream().sorted(Map.Entry.comparingByKey())
                        .map(key -> new Erased(key.getKey(), key.getValue())).toList());
    }
}
