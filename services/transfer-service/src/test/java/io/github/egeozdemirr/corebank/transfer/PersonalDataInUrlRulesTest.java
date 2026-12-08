package io.github.egeozdemirr.corebank.transfer;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.EvaluationResult;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The rule refuses each way personal data could reach a URL, and lets the controllers' real parameters through. */
class PersonalDataInUrlRulesTest {

    @Test
    void identifiersNumbersEnumsAndAllowedText_pass() {
        EvaluationResult result = evaluate(AllowedParameters.class);

        assertThat(result.hasViolation()).as(result.getFailureReport().toString()).isFalse();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("violations")
    void personalDataInTheUrl_isRefused(String violation, Class<?> controller, String reason) {
        EvaluationResult result = evaluate(controller);

        assertThat(result.hasViolation()).as(violation).isTrue();
        assertThat(result.getFailureReport().getDetails()).singleElement().asString().contains(reason);
    }

    static Stream<Arguments> violations() {
        return Stream.of(
                Arguments.of("an IBAN in the path", IbanInPath.class, "path variable named like personal data"),
                Arguments.of("text in the path", TextInPath.class, "path variable of type String, not UUID"),
                Arguments.of("a TCKN named by the annotation", TcknNamedByAnnotation.class,
                        "query parameter named like personal data"),
                Arguments.of("a UUID named like personal data", EmailNamedUuid.class,
                        "query parameter named like personal data"),
                Arguments.of("free text in the query", FreeTextInQuery.class, "text is allowed only for"));
    }

    private static EvaluationResult evaluate(Class<?> controller) {
        JavaClasses classes = new ClassFileImporter().importClasses(controller);
        return PersonalDataInUrlRules.URL_PARAMETERS_CARRY_NO_PERSONAL_DATA.evaluate(classes);
    }

    enum Status { ACTIVE }

    @RestController
    static class AllowedParameters {
        @GetMapping("/things/{thingId}")
        String get(@PathVariable UUID thingId, @RequestParam int page, @RequestParam(required = false) Status status,
                @RequestParam(required = false) String correlationId, @RequestParam("eventType") String type) {
            return String.join(" ", thingId.toString(), String.valueOf(page), String.valueOf(status),
                    correlationId, type);
        }
    }

    @RestController
    static class IbanInPath {
        @GetMapping("/accounts/{iban}")
        String get(@PathVariable UUID iban) {
            return iban.toString();
        }
    }

    @RestController
    static class TextInPath {
        @GetMapping("/things/{reference}")
        String get(@PathVariable String reference) {
            return reference;
        }
    }

    @RestController
    static class TcknNamedByAnnotation {
        @GetMapping("/things")
        String get(@RequestParam(name = "tckn") long value) {
            return String.valueOf(value);
        }
    }

    @RestController
    static class EmailNamedUuid {
        @GetMapping("/things")
        String get(@RequestParam UUID emailId) {
            return emailId.toString();
        }
    }

    @RestController
    static class FreeTextInQuery {
        @GetMapping("/things")
        String get(@RequestParam String search) {
            return search;
        }
    }
}
