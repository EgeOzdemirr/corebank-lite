package io.github.egeozdemirr.corebank.account;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.account.domain.identity.Iban;
import io.github.egeozdemirr.corebank.account.infrastructure.crypto.ProtectedColumn;
import io.github.egeozdemirr.corebank.account.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.account.support.SyntheticData;
import io.github.egeozdemirr.corebank.account.support.TestTokenConfiguration;
import io.github.egeozdemirr.corebank.account.support.TestTokens;
import io.github.egeozdemirr.corebank.contracts.ContractSchemaValidator;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** End to end through HTTP, the service layer, Flyway-managed PostgreSQL and the outbox. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresContainerConfiguration.class, TestTokenConfiguration.class})
class AccountApiIT {

    private static final String ACCOUNTS = "/api/v1/accounts";
    private static final UUID TRY_FUNDING_ACCOUNT = UUID.fromString("00000000-0000-4000-8000-000000000001");

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private FieldCipher cipher;

    private final ContractSchemaValidator contractValidator = new ContractSchemaValidator();

    @Test
    void openAccountWithDeposit_updatesBalancesLedgerAndOutboxTogether() {
        BigDecimal fundingBefore = balanceOf(TRY_FUNDING_ACCOUNT);

        MvcTestResult created = openAccount("TRY", "1500.00", "trace-it-1");

        assertThat(created).hasStatus(HttpStatus.CREATED);
        UUID accountId = UUID.fromString(read(created).get("accountId").asString());
        assertThat(balanceOf(accountId)).isEqualByComparingTo("1500.00");
        assertThat(balanceOf(TRY_FUNDING_ACCOUNT)).isEqualByComparingTo(fundingBefore.subtract(new BigDecimal("1500")));

        assertThat(get(ACCOUNTS + "/{id}/balance", accountId).exchange())
                .hasStatus(HttpStatus.OK)
                .bodyJson().extractingPath("$.balance.amount").isEqualTo("1500.00");
        assertThat(get(ACCOUNTS + "/{id}/ledger-entries", accountId).exchange())
                .hasStatus(HttpStatus.OK)
                .bodyJson().extractingPath("$.entries[0].direction").isEqualTo("CREDIT");
        assertThat(signedTotalOfPostingsTouching(accountId)).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void fundingAccount_isNeitherWrittenNorStoresABalance() {
        long versionBefore = fundingVersion();

        openAccount("TRY", "20.00", "trace-it-5");

        assertThat(fundingVersion()).isEqualTo(versionBefore);
        assertThat(jdbcClient.sql("SELECT balance IS NULL FROM account WHERE id = :id")
                .param("id", TRY_FUNDING_ACCOUNT).query(Boolean.class).single()).isTrue();
        String derivedBalance = balanceOf(TRY_FUNDING_ACCOUNT).toPlainString();
        assertThat(get(ACCOUNTS + "/{id}", TRY_FUNDING_ACCOUNT).exchange())
                .hasStatus(HttpStatus.OK)
                .bodyJson().extractingPath("$.balance.amount").isEqualTo(derivedBalance);
    }

    @Test
    void openAccount_writesContractConformingEventToOutbox() {
        MvcTestResult created = openAccount("TRY", null, "trace-it-2");
        String accountId = read(created).get("accountId").asString();

        Map<String, Object> row = jdbcClient.sql("""
                        SELECT id, topic, partition_key, event_type, schema_version, payload_ciphertext
                          FROM outbox_event WHERE aggregate_id = :id
                        """)
                .param("id", UUID.fromString(accountId))
                .query().singleRow();

        assertThat(row).containsEntry("topic", EventCatalog.ACCOUNT_OPENED_V1.topic())
                .containsEntry("partition_key", accountId)
                .containsEntry("event_type", "AccountOpened")
                .containsEntry("schema_version", 1);
        String payload = cipher.decrypt((byte[]) row.get("payload_ciphertext"), ProtectedColumn.OUTBOX_EVENT_PAYLOAD,
                (UUID) row.get("id"));
        assertThat(contractValidator.validate(EventCatalog.ACCOUNT_OPENED_V1, payload)).isEmpty();
        JsonNode event = jsonMapper.readTree(payload);
        assertThat(event.get("correlationId").asString()).isEqualTo("trace-it-2");
        assertThat(event.get("actorUserId").asString()).isEqualTo(TestTokens.ACCOUNT_ADMIN_USER);
        assertThat(event.get("payload").get("accountId").asString()).isEqualTo(accountId);
    }

    @Test
    void generatedIbans_areValidAndUnique() {
        String first = read(openAccount("TRY", null, "trace-it-3")).get("iban").asString();
        String second = read(openAccount("TRY", null, "trace-it-3")).get("iban").asString();

        assertThat(new Iban(first).value()).startsWith("TR").contains("99999");
        assertThat(first).isNotEqualTo(second);
    }

    @Test
    void rejectedOpening_leavesNoTrace() {
        long accountsBefore = count("account");
        long outboxBefore = count("outbox_event");

        assertThat(openAccount("GBP", "10.00", "trace-it-4"))
                .hasStatus(HttpStatus.BAD_REQUEST)
                .bodyJson().extractingPath("$.errorCode").isEqualTo("UNSUPPORTED_CURRENCY");
        assertThat(count("account")).isEqualTo(accountsBefore);
        assertThat(count("outbox_event")).isEqualTo(outboxBefore);
    }

    @Test
    void unknownAccount_isNotFound() {
        assertThat(get(ACCOUNTS + "/{id}/ledger-entries", UUID.randomUUID()).exchange())
                .hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void customer_seesOwnAccountOnly_andSomeoneElsesLooksUnknown() {
        UUID customerId = UUID.randomUUID();
        UUID own = UUID.fromString(read(openAccount(customerId, "TRY", "10.00", "trace-it-6"))
                .get("accountId").asString());
        UUID foreign = UUID.fromString(read(openAccount("TRY", "10.00", "trace-it-6"))
                .get("accountId").asString());
        String customerToken = TestTokens.bearer(TestTokens.customer(customerId));

        assertThat(mvc.get().uri(ACCOUNTS + "/{id}/balance", own)
                .header(HttpHeaders.AUTHORIZATION, customerToken).exchange())
                .hasStatus(HttpStatus.OK);
        assertThat(mvc.get().uri(ACCOUNTS + "/{id}/balance", foreign)
                .header(HttpHeaders.AUTHORIZATION, customerToken).exchange())
                .hasStatus(HttpStatus.NOT_FOUND)
                .bodyJson().extractingPath("$.errorCode").isEqualTo("ACCOUNT_NOT_FOUND");
        assertThat(mvc.post().uri(ACCOUNTS).header(HttpHeaders.AUTHORIZATION, customerToken)
                .contentType(MediaType.APPLICATION_JSON).content(openingRequest(customerId, "TRY", null))
                .exchange())
                .hasStatus(HttpStatus.FORBIDDEN);
    }

    @Test
    void accountList_isNewestFirst_everyAccountForAdministrators_ownOnlyForCustomers() {
        UUID customerId = UUID.randomUUID();
        UUID older = idOf(openAccount(customerId, "TRY", null, "trace-it-7"));
        UUID newer = idOf(openAccount(customerId, "TRY", "5.00", "trace-it-7"));
        UUID foreign = idOf(openAccount("TRY", null, "trace-it-7"));
        String customerToken = TestTokens.bearer(TestTokens.customer(customerId));

        JsonNode everyAccount = read(get(ACCOUNTS + "?size=3").exchange());
        JsonNode own = read(mvc.get().uri(ACCOUNTS).header(HttpHeaders.AUTHORIZATION, customerToken).exchange());
        JsonNode ownSecondPage = read(mvc.get().uri(ACCOUNTS + "?page=1&size=1")
                .header(HttpHeaders.AUTHORIZATION, customerToken).exchange());

        assertThat(accountIdsOf(everyAccount)).containsExactly(foreign, newer, older);
        assertThat(everyAccount.get("totalAccounts").asLong()).isGreaterThan(3);
        assertThat(accountIdsOf(own)).containsExactly(newer, older);
        assertThat(own.get("accounts").get(0).get("balance").get("amount").asString()).isEqualTo("5.00");
        assertThat(own.get("totalAccounts").asLong()).isEqualTo(2);
        assertThat(accountIdsOf(ownSecondPage)).containsExactly(older);
        assertThat(own.toString()).doesNotContainIgnoringCase("tckn");
    }

    /** The seeded funding accounts are the oldest rows, so the last one-item page holds one of them. */
    @Test
    void accountList_showsAFundingAccountsLedgerBalanceToAdministrators() {
        long total = read(get(ACCOUNTS + "?size=1").exchange()).get("totalAccounts").asLong();

        JsonNode oldest = read(get(ACCOUNTS + "?size=1&page={page}", total - 1).exchange()).get("accounts").get(0);

        assertThat(oldest.get("accountType").asString()).isEqualTo("FUNDING");
        assertThat(new BigDecimal(oldest.get("balance").get("amount").asString()))
                .isEqualByComparingTo(balanceOf(UUID.fromString(oldest.get("accountId").asString())));
    }

    @Test
    void withoutToken_nothingIsServed_notEvenTheApiDocument() {
        assertThat(mvc.get().uri(ACCOUNTS + "/{id}", TRY_FUNDING_ACCOUNT).exchange())
                .hasStatus(HttpStatus.UNAUTHORIZED)
                .bodyJson().extractingPath("$.errorCode").isEqualTo("UNAUTHENTICATED");
        assertThat(mvc.get().uri("/v3/api-docs").exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void apiDocument_isClosedOutsideTheLocalProfile_evenWithAToken() {
        assertThat(mvc.get().uri("/v3/api-docs")
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(TestTokens.accountAdministrator()))
                .exchange())
                .hasStatus(HttpStatus.FORBIDDEN);
    }

    /** The record is in the outbox, encrypted, by the time the answer is given (ADR-0037). */
    @Test
    void whatStaffSee_isAnEventInTheOutbox_withIdsAndTheReasonOnly() {
        MvcTestResult created = openAccount("TRY", "10.00", "trace-it-8");
        UUID accountId = idOf(created);

        assertThat(get(ACCOUNTS + "/{id}", accountId).header("X-Correlation-Id", "view-it-1").exchange())
                .hasStatus(HttpStatus.OK);

        JsonNode view = singleView("view-it-1");
        assertThat(view.get("actorUserId").asString()).isEqualTo(TestTokens.ACCOUNT_ADMIN_USER);
        assertThat(view.get("payload").get("reasonCode").asString()).isEqualTo("CUSTOMER_REQUEST");
        assertThat(view.get("payload").get("outcome").asString()).isEqualTo("SHOWN");
        assertThat(view.get("payload").get("accountIds").get(0).asString()).isEqualTo(accountId.toString());
        assertThat(view.toString()).doesNotContain(read(created).get("iban").asString(),
                read(created).get("holderName").asString());
    }

    /** They are told that the account does not exist; the refusal outlives the exception that says so. */
    @Test
    void anAccountOfSomebodyElse_isNotFound_andTheRefusalIsAnEvent() {
        UUID foreign = idOf(openAccount("TRY", null, "trace-it-9"));

        assertThat(mvc.get().uri(ACCOUNTS + "/{id}/balance", foreign)
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(TestTokens.customer(UUID.randomUUID())))
                .header("X-Correlation-Id", "view-it-2").exchange())
                .hasStatus(HttpStatus.NOT_FOUND);

        JsonNode view = singleView("view-it-2");
        assertThat(view.get("actorUserId").asString()).isEqualTo(TestTokens.CUSTOMER_USER);
        assertThat(view.get("payload").get("outcome").asString()).isEqualTo("REFUSED");
        assertThat(view.get("payload").get("reasonCode").isNull()).isTrue();
        assertThat(view.get("payload").get("accountIds").get(0).asString()).isEqualTo(foreign.toString());
    }

    private JsonNode singleView(String correlationId) {
        List<String> views = jdbcClient.sql("""
                        SELECT id, payload_ciphertext FROM outbox_event WHERE event_type = 'AccountViewed'
                        """)
                .query((row, number) -> cipher.decrypt(row.getBytes("payload_ciphertext"),
                        ProtectedColumn.OUTBOX_EVENT_PAYLOAD, row.getObject("id", UUID.class))).list();
        String view = views.stream()
                .filter(payload -> jsonMapper.readTree(payload).get("correlationId").asString().equals(correlationId))
                .reduce((first, second) -> {
                    throw new AssertionError("More than one view is recorded");
                }).orElseThrow();
        assertThat(contractValidator.validate(EventCatalog.ACCOUNT_VIEWED_V1, view)).isEmpty();
        return jsonMapper.readTree(view);
    }

    private MockMvcTester.MockMvcRequestBuilder get(String uriTemplate, Object... uriVariables) {
        return mvc.get().uri(uriTemplate, uriVariables).param("reason", "CUSTOMER_REQUEST")
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(TestTokens.accountAdministrator()));
    }

    private MvcTestResult openAccount(String currency, String deposit, String correlationId) {
        return openAccount(UUID.randomUUID(), currency, deposit, correlationId);
    }

    /** Sends the retired actor header too: the recorded actor must still be the token's subject. */
    private MvcTestResult openAccount(UUID customerId, String currency, String deposit, String correlationId) {
        return mvc.post().uri(ACCOUNTS)
                .contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(TestTokens.accountAdministrator()))
                .header("X-Correlation-Id", correlationId)
                .header("X-Actor-User-Id", "spoofed-actor")
                .content(openingRequest(customerId, currency, deposit))
                .exchange();
    }

    private static String openingRequest(UUID customerId, String currency, String deposit) {
        String depositField = deposit == null ? "" : ", \"openingDeposit\": \"" + deposit + "\"";
        return """
                {"customerId": "%s", "holderName": "%s", "holderTckn": "%s", "currency": "%s"%s}
                """.formatted(customerId, SyntheticData.fullName(), SyntheticData.tckn(), currency, depositField);
    }

    private UUID idOf(MvcTestResult opened) {
        return UUID.fromString(read(opened).get("accountId").asString());
    }

    private static List<UUID> accountIdsOf(JsonNode page) {
        return page.get("accounts").valueStream().map(account -> UUID.fromString(account.get("accountId").asString()))
                .toList();
    }

    private JsonNode read(MvcTestResult result) {
        return jsonMapper.readTree(result.getResponse().getContentAsByteArray());
    }

    /** Through the API, so funding accounts report their ledger-derived balance (ADR-0003). */
    private BigDecimal balanceOf(UUID accountId) {
        MvcTestResult balance = get(ACCOUNTS + "/{id}/balance", accountId).exchange();
        return new BigDecimal(read(balance).get("balance").get("amount").asString());
    }

    private BigDecimal signedTotalOfPostingsTouching(UUID accountId) {
        return jdbcClient.sql("""
                        SELECT COALESCE(SUM(CASE direction WHEN 'CREDIT' THEN amount ELSE -amount END), 0)
                          FROM ledger_entry
                         WHERE posting_id IN (SELECT posting_id FROM ledger_entry WHERE account_id = :id)
                        """)
                .param("id", accountId).query(BigDecimal.class).single();
    }

    private long fundingVersion() {
        return jdbcClient.sql("SELECT version FROM account WHERE id = :id")
                .param("id", TRY_FUNDING_ACCOUNT).query(Long.class).single();
    }

    private long count(String table) {
        return jdbcClient.sql("SELECT COUNT(*) FROM " + table).query(Long.class).single();
    }
}
