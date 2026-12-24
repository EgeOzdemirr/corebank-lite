package io.github.egeozdemirr.corebank.itgc.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.context.request.ServletWebRequest;

/** Every error answer carries an errorCode and none of the exception's own words. */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void anUnexpectedError_keepsItsDetailsInTheLog() {
        ProblemDetail problem = handler.handleUnexpected(new IllegalStateException("a detail"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR.value());
        assertThat(problem.getDetail()).doesNotContain("a detail");
        assertThat(problem.getProperties())
                .isEqualTo(Map.of(GlobalExceptionHandler.ERROR_CODE_PROPERTY, GlobalExceptionHandler.INTERNAL_ERROR));
    }

    @Test
    void aRequestTheFrameworkRefuses_isAnInvalidRequest() throws Exception {
        ResponseEntity<Object> response = handler.handleException(
                new HttpRequestMethodNotSupportedException("PUT"),
                new ServletWebRequest(new MockHttpServletRequest()));

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(response.getBody()).isInstanceOfSatisfying(ProblemDetail.class, problem ->
                assertThat(problem.getProperties()).containsEntry(GlobalExceptionHandler.ERROR_CODE_PROPERTY,
                        GlobalExceptionHandler.INVALID_REQUEST));
    }
}
