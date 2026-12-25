package io.github.egeozdemirr.corebank.itgc.api;

import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.exception.DomainException;
import io.github.egeozdemirr.corebank.itgc.domain.exception.ErrorCategory;
import java.util.Map;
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
 * {@code errorCode}. Domain exceptions map by category, so a new one needs no change here.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    static final String ERROR_CODE_PROPERTY = "errorCode";
    static final String INVALID_REQUEST = "INVALID_REQUEST";
    static final String SOURCE_UNAVAILABLE = "SOURCE_UNAVAILABLE";
    static final String INTERNAL_ERROR = "INTERNAL_ERROR";

    private static final Logger LOG = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private static final Map<ErrorCategory, HttpStatus> STATUS_BY_CATEGORY = Map.of(
            ErrorCategory.NOT_FOUND, HttpStatus.NOT_FOUND,
            ErrorCategory.RULE_VIOLATION, HttpStatus.UNPROCESSABLE_CONTENT,
            ErrorCategory.CONFLICT, HttpStatus.CONFLICT,
            ErrorCategory.FORBIDDEN, HttpStatus.FORBIDDEN);

    @ExceptionHandler(DomainException.class)
    ProblemDetail handleDomainException(DomainException exception) {
        LOG.info("ITGC request refused: {}", exception.errorCode());
        return problem(STATUS_BY_CATEGORY.get(exception.category()), exception.getMessage(), exception.errorCode());
    }

    /** Without the user directory there is nothing to review; an empty review would look like a clean one. */
    @ExceptionHandler(SourceUnavailableException.class)
    ProblemDetail handleSourceUnavailable(SourceUnavailableException exception) {
        LOG.warn("ITGC request failed: the user directory gave no answer, reason={}", exception.reason());
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "The user directory cannot be read now.", SOURCE_UNAVAILABLE);
    }

    /** Last resort: details stay in the log, the client only learns that something went wrong. */
    @ExceptionHandler(Exception.class)
    ProblemDetail handleUnexpected(Exception exception) {
        LOG.error("Unexpected error", exception);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred.", INTERNAL_ERROR);
    }

    private static ProblemDetail problem(HttpStatus status, String detail, String errorCode) {
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(status, detail);
        problemDetail.setProperty(ERROR_CODE_PROPERTY, errorCode);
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
