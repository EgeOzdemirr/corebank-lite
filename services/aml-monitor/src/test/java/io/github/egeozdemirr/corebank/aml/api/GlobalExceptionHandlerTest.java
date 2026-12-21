package io.github.egeozdemirr.corebank.aml.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.domain.exception.ErrorCategory;
import org.junit.jupiter.api.Test;

/** Open/closed: every category a domain exception may pick has a status, so no exception falls through as 500. */
class GlobalExceptionHandlerTest {

    @Test
    void everyErrorCategory_hasAnHttpStatus() {
        for (ErrorCategory category : ErrorCategory.values()) {
            assertThat(GlobalExceptionHandler.statusFor(category)).as(category.name()).isNotNull();
        }
    }
}
