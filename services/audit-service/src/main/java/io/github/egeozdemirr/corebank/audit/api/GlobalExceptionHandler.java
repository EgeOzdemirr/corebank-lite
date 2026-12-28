package io.github.egeozdemirr.corebank.audit.api;

import io.github.egeozdemirr.corebank.audit.application.SubjectIndexNotBuiltException;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * The single place where exceptions become HTTP responses (RFC 9457 problem details), each with a stable
 * {@code errorCode}. The audit API has one error of its own, a search before its index is built; a broken chain is a
 * normal answer.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    static final String ERROR_CODE_PROPERTY = "errorCode";
    static final String INVALID_REQUEST = "INVALID_REQUEST";
    static final String INTERNAL_ERROR = "INTERNAL_ERROR";
    static final String SUBJECT_INDEX_NOT_BUILT = "SUBJECT_INDEX_NOT_BUILT";

    private static final Logger LOG = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /** It passes by itself: a job builds the index (ADR-0039). */
    @ExceptionHandler(SubjectIndexNotBuiltException.class)
    ProblemDetail handleIndexNotBuilt(SubjectIndexNotBuiltException exception) {
        LOG.warn("A search by subject was not answered: {}", exception.getMessage());
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "The index by subject is being built; try again in a few minutes.");
        problemDetail.setProperty(ERROR_CODE_PROPERTY, SUBJECT_INDEX_NOT_BUILT);
        return problemDetail;
    }

    /** Last resort: details stay in the log, the client only learns that something went wrong. */
    @ExceptionHandler(Exception.class)
    ProblemDetail handleUnexpected(Exception exception) {
        LOG.error("Unexpected error", exception);
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR,
                "An unexpected error occurred.");
        problemDetail.setProperty(ERROR_CODE_PROPERTY, INTERNAL_ERROR);
        return problemDetail;
    }

    /** Framework-detected request errors (unknown path, wrong method) get an errorCode too. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception exception, @Nullable Object body,
                                                             HttpHeaders headers, HttpStatusCode statusCode,
                                                             WebRequest request) {
        ResponseEntity<Object> response = super.handleExceptionInternal(exception, body, headers, statusCode, request);
        if (response != null && response.getBody() instanceof ProblemDetail problemDetail
                && statusCode.is4xxClientError()) {
            problemDetail.setProperty(ERROR_CODE_PROPERTY, INVALID_REQUEST);
        }
        return response;
    }
}
