package io.github.egeozdemirr.corebank.transfer.api.grpc;

import java.io.Serial;

/** A gRPC request field that cannot be read at all (not a UUID, not an amount); the domain checks everything else. */
class InvalidGrpcRequestException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    InvalidGrpcRequestException(String message) {
        super(message);
    }

    InvalidGrpcRequestException(String message, Throwable cause) {
        super(message, cause);
    }
}
