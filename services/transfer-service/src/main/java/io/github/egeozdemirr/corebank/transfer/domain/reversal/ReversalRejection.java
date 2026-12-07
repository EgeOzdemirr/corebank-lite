package io.github.egeozdemirr.corebank.transfer.domain.reversal;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Why a reversal ended without moving money: a checker's "no", or a definite refusal of the compensating posting by
 * account-service (for example INSUFFICIENT_FUNDS on the credited account). A stable code, never free text.
 */
public record ReversalRejection(String code) {

    // Declared first: the constant below is built with it during class initialisation.
    private static final Pattern FORMAT = Pattern.compile("^[A-Z][A-Z0-9_]*$");

    /** A checker turned the reversal down. */
    public static final ReversalRejection REJECTED_BY_CHECKER = new ReversalRejection("REJECTED_BY_CHECKER");

    public ReversalRejection {
        Objects.requireNonNull(code, "code");
        if (!FORMAT.matcher(code).matches()) {
            throw new IllegalArgumentException("Rejection code must be an upper-case code such as INSUFFICIENT_FUNDS");
        }
    }

    @Override
    public String toString() {
        return code;
    }
}
