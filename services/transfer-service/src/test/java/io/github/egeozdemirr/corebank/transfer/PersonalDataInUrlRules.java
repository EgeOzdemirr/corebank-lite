package io.github.egeozdemirr.corebank.transfer;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaParameter;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import java.lang.reflect.Parameter;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Paths and query strings are written to access logs, proxy logs, browser history and span attributes (ADR-0019), so
 * they carry no personal data. A path variable is a UUID; a query parameter is a number, a boolean, an enum, a UUID,
 * or one of the few text parameters whose format cannot hold personal data. No path or query parameter is named like
 * personal data, whatever its type; a TCKN, an IBAN or a name travels only in a request or response body.
 */
final class PersonalDataInUrlRules {

    /** Free text in the query, each validated against a format that cannot hold personal data. */
    static final Set<String> TEXT_QUERY_PARAMETERS = Set.of("correlationId", "eventType");

    private static final Pattern PERSONAL_DATA_NAME = Pattern.compile(
            "(?i).*(iban|tckn|name|phone|email|address).*");
    private static final Set<Class<?>> SCALAR_QUERY_TYPES = Set.of(int.class, long.class, boolean.class,
            Integer.class, Long.class, Boolean.class, UUID.class);

    static final ArchRule URL_PARAMETERS_CARRY_NO_PERSONAL_DATA = methods()
            .that().areDeclaredInClassesThat().areAnnotatedWith(RestController.class)
            .should(new UrlParametersCarryNoPersonalData());

    private PersonalDataInUrlRules() {
    }

    private static final class UrlParametersCarryNoPersonalData extends ArchCondition<JavaMethod> {

        UrlParametersCarryNoPersonalData() {
            super("take only identifiers, numbers, enums and the allowed text from the path and the query");
        }

        @Override
        public void check(JavaMethod method, ConditionEvents events) {
            Parameter[] compiled = method.reflect().getParameters();
            for (JavaParameter parameter : method.getParameters()) {
                Parameter declared = compiled[parameter.getIndex()];
                reasonToRefuse(parameter, declared).ifPresent(reason -> events.add(SimpleConditionEvent.violated(
                        method, "%s, parameter %s: %s".formatted(method.getFullName(), declared.getName(), reason))));
            }
        }

        private static Optional<String> reasonToRefuse(JavaParameter parameter, Parameter declared) {
            if (parameter.isAnnotatedWith(PathVariable.class)) {
                PathVariable pathVariable = parameter.getAnnotationOfType(PathVariable.class);
                return refusePathVariable(urlName(pathVariable.value(), pathVariable.name(), declared),
                        parameter.getRawType());
            }
            if (parameter.isAnnotatedWith(RequestParam.class)) {
                RequestParam requestParam = parameter.getAnnotationOfType(RequestParam.class);
                return refuseQueryParameter(urlName(requestParam.value(), requestParam.name(), declared),
                        parameter.getRawType());
            }
            return Optional.empty();
        }

        private static Optional<String> refusePathVariable(String name, JavaClass type) {
            if (PERSONAL_DATA_NAME.matcher(name).matches()) {
                return Optional.of("path variable named like personal data");
            }
            if (!type.isEquivalentTo(UUID.class)) {
                return Optional.of("path variable of type " + type.getSimpleName() + ", not UUID");
            }
            return Optional.empty();
        }

        private static Optional<String> refuseQueryParameter(String name, JavaClass type) {
            if (PERSONAL_DATA_NAME.matcher(name).matches()) {
                return Optional.of("query parameter named like personal data");
            }
            if (isAllowedQueryType(name, type)) {
                return Optional.empty();
            }
            return Optional.of("query parameter of type " + type.getSimpleName()
                    + "; text is allowed only for " + TEXT_QUERY_PARAMETERS);
        }

        private static boolean isAllowedQueryType(String name, JavaClass type) {
            boolean scalar = type.isEnum() || SCALAR_QUERY_TYPES.stream().anyMatch(type::isEquivalentTo);
            boolean allowedText = type.isEquivalentTo(String.class) && TEXT_QUERY_PARAMETERS.contains(name);
            return scalar || allowedText;
        }

        /** The name in the URL: the annotation's, or the Java parameter's (compiled with -parameters). */
        private static String urlName(String value, String name, Parameter declared) {
            if (!value.isBlank()) {
                return value;
            }
            return name.isBlank() ? declared.getName() : name;
        }
    }
}
