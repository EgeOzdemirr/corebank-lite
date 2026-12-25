package io.github.egeozdemirr.corebank.transfer.domain.policy;

/** A version of the transfer policy is configured with other values than the ones it was registered with. */
public class TransferPolicyConflictException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public TransferPolicyConflictException(int version) {
        super("the transfer policy v" + version + " was registered with other values;"
                + " changed thresholds or limits need a new version");
    }
}
