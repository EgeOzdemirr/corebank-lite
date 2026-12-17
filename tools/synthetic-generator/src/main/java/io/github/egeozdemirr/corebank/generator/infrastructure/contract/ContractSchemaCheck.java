package io.github.egeozdemirr.corebank.generator.infrastructure.contract;

import com.networknt.schema.Error;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.util.List;

/**
 * Checks an event's JSON against its published schema, as P1's producers do in their tests with the contracts'
 * {@code ContractSchemaValidator}. That class ships in the contracts test jar, so the generator, which checks every
 * event when it runs, keeps this copy of it.
 */
final class ContractSchemaCheck {

    private static final String CLASSPATH_PREFIX = "classpath:";

    private final SchemaRegistry registry = SchemaRegistry.withDefaultDialect(
            SpecificationVersion.DRAFT_2020_12,
            builder -> builder.schemaIdResolvers(resolvers -> resolvers.mapPrefix(
                    EventCatalog.SCHEMA_ID_BASE, CLASSPATH_PREFIX + EventCatalog.SCHEMA_CLASSPATH_ROOT)));

    /** Returns the validation errors; an empty list means the JSON conforms to the schema. */
    List<String> validate(EventCatalog event, String json) {
        Schema schema = registry.getSchema(SchemaLocation.of(event.schemaId()));
        List<Error> errors = schema.validate(json, InputFormat.JSON,
                context -> context.executionConfig(config -> config.formatAssertionsEnabled(true)));
        return errors.stream().map(Error::toString).toList();
    }
}
