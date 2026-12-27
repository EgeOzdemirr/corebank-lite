package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.domain.exception.DomainException;
import io.github.egeozdemirr.corebank.aml.domain.exception.ErrorCategory;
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
 * Where exceptions of the AML API become problem details (RFC 9457), each with a stable {@code errorCode}. Domain
 * exceptions map by category, so a new one needs no change here.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    static final String ERROR_CODE = "errorCode";
    static final String INVALID_REQUEST = "INVALID_REQUEST";
    static final String INTERNAL_ERROR = "INTERNAL_ERROR";

    private static final Logger LOG = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private static final Map<ErrorCategory, HttpStatus> STATUS_BY_CATEGORY = Map.of(
            ErrorCategory.INVALID_REQUEST, HttpStatus.BAD_REQUEST,
            ErrorCategory.NOT_FOUND, HttpStatus.NOT_FOUND,
            ErrorCategory.RULE_VIOLATION, HttpStatus.UNPROCESSABLE_CONTENT,
            ErrorCategory.CONFLICT, HttpStatus.CONFLICT,
            ErrorCategory.FORBIDDEN, HttpStatus.FORBIDDEN);

    @ExceptionHandler(DomainException.class)
    ProblemDetail handleDomainException(DomainException exception) {
        LOG.info("AML request refused: {}", exception.errorCode());
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(STATUS_BY_CATEGORY.get(exception.category()),
                exception.getMessage());
        exception.details().forEach(problem::setProperty);
        return withErrorCode(problem, exception.errorCode());
    }

    /** Last resort: the details stay in the log; the caller learns only that something went wrong. */
    @ExceptionHandler(Exception.class)
    ProblemDetail handleUnexpected(Exception exception) {
        LOG.error("Unexpected error in the AML API", exception);
        return withErrorCode(ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR,
                "An unexpected error occurred."), INTERNAL_ERROR);
    }

    /** Errors Spring finds in the request itself (a malformed id, an unknown parameter) get a code too. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception exception, @Nullable Object body,
                                                             HttpHeaders headers, HttpStatusCode statusCode,
                                                             WebRequest request) {
        ResponseEntity<Object> response = super.handleExceptionInternal(exception, body, headers, statusCode, request);
        if (response != null && response.getBody() instanceof ProblemDetail problem && statusCode.is4xxClientError()) {
            withErrorCode(problem, INVALID_REQUEST);
        }
        return response;
    }

    static HttpStatus statusFor(ErrorCategory category) {
        return STATUS_BY_CATEGORY.get(category);
    }

    private static ProblemDetail withErrorCode(ProblemDetail problem, String errorCode) {
        problem.setProperty(ERROR_CODE, errorCode);
        return problem;
    }
}
