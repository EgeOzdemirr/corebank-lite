package io.github.egeozdemirr.corebank.aml.infrastructure.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.aml.application.AmlView;
import io.github.egeozdemirr.corebank.aml.application.ViewEvents;
import io.github.egeozdemirr.corebank.aml.application.ViewedItems;
import io.github.egeozdemirr.corebank.aml.application.ViewedItems.Resource;
import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerId;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import io.github.egeozdemirr.corebank.aml.domain.viewing.ViewReason;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntryId;
import io.github.egeozdemirr.corebank.aml.support.KafkaContainerConfiguration;
import io.github.egeozdemirr.corebank.aml.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.contracts.ContractSchemaValidator;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

/** Looks at the monitoring's data as events in the outbox (ADR-0038), each kind of them as its schema wants it. */
@SpringBootTest
@Import({PostgresContainerConfiguration.class, KafkaContainerConfiguration.class})
class RecordedViewsIT {

    @Autowired
    private ViewEvents events;
    @Autowired
    private TransactionTemplate transaction;
    @Autowired
    private JdbcClient jdbc;

    private final ContractSchemaValidator contracts = new ContractSchemaValidator();
    private final StaffId reader = new StaffId("reader-" + UUID.randomUUID());

    @ParameterizedTest
    @EnumSource(Resource.class)
    void everythingThatIsShown_hasItsPlaceInTheContract(Resource resource) {
        AmlView view = lookAt(resource, ViewReason.INVESTIGATION);

        transaction.executeWithoutResult(status -> events.viewed(view));

        assertThat(recorded()).contains("\"resource\":\"" + resource + "\"");
    }

    @ParameterizedTest
    @EnumSource(ViewReason.class)
    void everyReason_hasItsPlaceInTheContract(ViewReason reason) {
        AmlView view = lookAt(Resource.CASE, reason);

        transaction.executeWithoutResult(status -> events.viewed(view));

        assertThat(recorded()).contains("\"reasonCode\":\"" + reason + "\"");
    }

    /** Written apart from the read, a record could be missing while its answer was given. */
    @Test
    void aViewOutsideTheReadsTransaction_isRefused() {
        AmlView view = lookAt(Resource.CASE, ViewReason.CASEWORK);

        assertThatThrownBy(() -> events.viewed(view)).isInstanceOf(IllegalTransactionStateException.class);
    }

    private String recorded() {
        byte[] stored = jdbc.sql("SELECT payload_ciphertext FROM outbox_event WHERE partition_key = ?")
                .param(reader.value()).query((row, number) -> row.getBytes(1)).single();
        String event = new String(stored, StandardCharsets.UTF_8);
        assertThat(contracts.validate(EventCatalog.AML_VIEWED_V1, event)).isEmpty();
        return event;
    }

    private AmlView lookAt(Resource resource, ViewReason reason) {
        return new AmlView(new ViewedItems(resource, List.of(new AlertId(UUID.randomUUID())),
                List.of(new CaseId(UUID.randomUUID())), List.of(new AccountId(UUID.randomUUID())),
                List.of(new CustomerId(UUID.randomUUID())), List.of(new WhitelistEntryId(UUID.randomUUID()))),
                reason, new StaffAction(reader, Instant.parse("2026-12-27T09:00:00Z")));
    }
}
