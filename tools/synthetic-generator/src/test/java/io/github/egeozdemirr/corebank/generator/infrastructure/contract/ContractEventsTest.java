package io.github.egeozdemirr.corebank.generator.infrastructure.contract;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.generator.domain.GeneratedTraffic;
import io.github.egeozdemirr.corebank.generator.domain.SyntheticEvent;
import io.github.egeozdemirr.corebank.generator.domain.SyntheticEvent.AccountOpening;
import io.github.egeozdemirr.corebank.generator.domain.SyntheticEvent.TransferPosting;
import io.github.egeozdemirr.corebank.generator.domain.TrafficGenerator;
import io.github.egeozdemirr.corebank.generator.support.FixedNames;
import io.github.egeozdemirr.corebank.generator.support.TestSettings;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class ContractEventsTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final GeneratedTraffic TRAFFIC = new TrafficGenerator()
            .generate(TestSettings.small(), new FixedNames());

    private final ContractEvents contractEvents = new ContractEvents(JSON);

    @Test
    void everyEvent_followsItsSchema_andIsKeyedByItsAccount() {
        for (SyntheticEvent event : TRAFFIC.events()) {
            ContractMessage message = contractEvents.toMessage(event);

            assertThat(message.key()).isEqualTo(event.partitionKey().toString());
            assertThat(message.eventId()).isEqualTo(event.eventId().toString());
            JsonNode value = JSON.readTree(message.json());
            assertThat(value.get("eventId").stringValue()).isEqualTo(message.eventId());
            assertThat(value.get("eventType").stringValue()).isEqualTo(message.definition().eventType());
            assertThat(value.get("actorUserId").stringValue()).isEqualTo(event.actor().value());
        }
    }

    @Test
    void accountOpened_goesToItsTopic_withTheAccount() {
        AccountOpening opening = first(AccountOpening.class);
        ContractMessage message = contractEvents.toMessage(opening);
        JsonNode payload = JSON.readTree(message.json()).get("payload");

        assertThat(message.topic()).isEqualTo(EventCatalog.ACCOUNT_OPENED_V1.topic());
        assertThat(payload.get("accountId").stringValue()).isEqualTo(opening.account().accountId().toString());
        assertThat(payload.get("iban").stringValue()).isEqualTo(opening.account().iban().value());
        assertThat(payload.get("holderName").stringValue()).startsWith(FixedNames.PREFIX);
        assertThat(payload.has("tckn")).isFalse();
    }

    @Test
    void transferPosted_namesTheTargetsHolderAsBeneficiary_andItsCheckerOrNull() {
        TransferPosting posting = first(TransferPosting.class);
        JsonNode payload = JSON.readTree(contractEvents.toMessage(posting).json()).get("payload");

        assertThat(payload.get("beneficiaryName").stringValue()).isEqualTo(posting.target().holderName());
        assertThat(payload.get("amount").get("amount").stringValue()).isEqualTo(posting.amount().plainAmount());
        assertThat(payload.get("sourceAccountId").stringValue()).isEqualTo(posting.source().accountId().toString());
        assertThat(payload.get("checkerUserId").isNull()).isEqualTo(posting.checker().isEmpty());
        assertThat(payload.get("initiatingClientId").isNull()).isTrue();
    }

    @Test
    void schemaCheck_findsAnEventThatBreaksItsSchema() {
        assertThat(new ContractSchemaCheck().validate(EventCatalog.ACCOUNT_OPENED_V1, "{\"eventId\":\"x\"}"))
                .isNotEmpty();
    }

    private static <T extends SyntheticEvent> T first(Class<T> type) {
        return TRAFFIC.events().stream().filter(type::isInstance).map(type::cast).findFirst().orElseThrow();
    }
}
