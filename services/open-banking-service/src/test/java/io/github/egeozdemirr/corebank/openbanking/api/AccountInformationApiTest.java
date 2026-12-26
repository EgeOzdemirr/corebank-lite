package io.github.egeozdemirr.corebank.openbanking.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.support.ConsentApiTestConfiguration;
import io.github.egeozdemirr.corebank.openbanking.support.FakeAccountDirectory;
import io.github.egeozdemirr.corebank.openbanking.support.FakeAccountInformation;
import io.github.egeozdemirr.corebank.openbanking.support.InMemoryConsents;
import io.github.egeozdemirr.corebank.openbanking.support.RecordingConsentEvents;
import io.github.egeozdemirr.corebank.openbanking.support.RecordingInformationReads;
import io.github.egeozdemirr.corebank.openbanking.support.TestTokens;
import java.io.UnsupportedEncodingException;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Account information over HTTP (ADR-0026): the third party's token, the production security rules and the real
 * use cases over in-memory ports. Each answer carries ids, IBAN, currency and amounts only.
 */
@WebMvcTest({TppConsentController.class, CustomerConsentController.class, AccountInformationController.class})
@Import(ConsentApiTestConfiguration.class)
class AccountInformationApiTest {

    private static final String TPP_CONSENTS = "/api/v1/open-banking/consents";
    private static final String CUSTOMER_CONSENTS = "/api/v1/open-banking/customer/consents";

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private FakeAccountDirectory accounts;

    @Autowired
    private FakeAccountInformation ledger;

    @Autowired
    private InMemoryConsents consents;

    @Autowired
    private RecordingConsentEvents events;

    @Autowired
    private RecordingInformationReads reads;

    private final UUID firstAccount = UUID.randomUUID();
    private final UUID secondAccount = UUID.randomUUID();

    @BeforeEach
    void customerHasTwoOpenAccountsWithMoney() {
        accounts.reset();
        ledger.reset();
        consents.clear();
        events.clear();
        reads.clear();
        accounts.open(new AccountId(firstAccount), new CustomerId(TestTokens.CUSTOMER));
        accounts.open(new AccountId(secondAccount), new CustomerId(TestTokens.CUSTOMER));
        ledger.holds(new AccountId(firstAccount), "120.00", ConsentApiTestConfiguration.NOW);
        ledger.holds(new AccountId(secondAccount), "5.50", ConsentApiTestConfiguration.NOW);
    }

    @Test
    void accounts_listIdIbanAndCurrencyOnly() throws UnsupportedEncodingException {
        String consent = authorisedConsent();

        MvcTestResult listed = tpp(TPP_CONSENTS + "/" + consent + "/accounts", TestTokens.TPP);

        assertThat(listed).hasStatusOk();
        assertThat(listed).bodyJson().extractingPath("$.accounts[0].accountId").isEqualTo(firstAccount.toString());
        assertThat(listed).bodyJson().extractingPath("$.accounts[0].iban")
                .isEqualTo(accounts.ibanOf(new AccountId(firstAccount)).value());
        assertThat(listed).bodyJson().extractingPath("$.accounts[0].currency").isEqualTo("TRY");
        assertThat(listed.getResponse().getContentAsString())
                .doesNotContain("holder", "name", "tckn", TestTokens.CUSTOMER.toString());
    }

    @Test
    void balanceAndTransactions_carryAmountsAsDecimalStrings() throws UnsupportedEncodingException {
        String consent = authorisedConsent();
        String account = TPP_CONSENTS + "/" + consent + "/accounts/" + firstAccount;

        MvcTestResult balance = tpp(account + "/balance", TestTokens.TPP);
        MvcTestResult transactions = tpp(account + "/transactions?page=0&size=5", TestTokens.TPP);

        assertThat(balance).hasStatusOk().bodyJson().extractingPath("$.balance.amount").isEqualTo("120.00");
        assertThat(transactions).hasStatusOk();
        assertThat(transactions).bodyJson().extractingPath("$.transactions[0].direction").isEqualTo("CREDIT");
        assertThat(transactions).bodyJson().extractingPath("$.transactions[0].amount.amount").isEqualTo("120.00");
        assertThat(transactions).bodyJson().extractingPath("$.size").isEqualTo(5);
        assertThat(transactions.getResponse().getContentAsString()).doesNotContain("iban");
    }

    /** A read the audit trail could not show is answered with an error and none of the data (ADR-0026). */
    @Test
    void readThatCannotBeRecorded_answersWithoutTheData() throws UnsupportedEncodingException {
        String consent = authorisedConsent();
        reads.storeNothing();

        MvcTestResult balance = tpp(TPP_CONSENTS + "/" + consent + "/accounts/" + firstAccount + "/balance",
                TestTokens.TPP);

        assertThat(balance).hasStatus(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(balance.getResponse().getContentAsString()).doesNotContain("120.00");
    }

    @Test
    void closedAccount_isRefusedAndUnlisted_whileTheOtherIsStillRead() {
        String consent = authorisedConsent();
        accounts.closed(new AccountId(firstAccount), new CustomerId(TestTokens.CUSTOMER));

        MvcTestResult refused = tpp(TPP_CONSENTS + "/" + consent + "/accounts/" + firstAccount + "/balance",
                TestTokens.TPP);

        assertThat(refused).hasStatus(HttpStatus.CONFLICT).bodyJson().extractingPath("$.errorCode")
                .isEqualTo("CONSENT_ACCOUNT_NOT_AVAILABLE");
        assertThat(tpp(TPP_CONSENTS + "/" + consent + "/accounts", TestTokens.TPP)).bodyJson()
                .extractingPath("$.accounts[*].accountId").asArray().containsExactly(secondAccount.toString());
        assertThat(tpp(TPP_CONSENTS + "/" + consent + "/accounts/" + secondAccount + "/balance", TestTokens.TPP))
                .hasStatusOk();
    }

    @Test
    void revokedConsent_isForbidden() {
        String consent = authorisedConsent();
        customer(mvc.post(), CUSTOMER_CONSENTS + "/" + consent + "/revocation");

        MvcTestResult refused = tpp(TPP_CONSENTS + "/" + consent + "/accounts", TestTokens.TPP);

        assertThat(refused).hasStatus(HttpStatus.FORBIDDEN).hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(refused).bodyJson().extractingPath("$.errorCode").isEqualTo("CONSENT_NOT_VALID");
    }

    @Test
    void anotherThirdParty_andAnAccountOutsideTheConsent_areNotFound() {
        String consent = authorisedConsent();

        assertThat(tpp(TPP_CONSENTS + "/" + consent + "/accounts", TestTokens.OTHER_TPP))
                .hasStatus(HttpStatus.NOT_FOUND).bodyJson().extractingPath("$.errorCode")
                .isEqualTo("CONSENT_NOT_FOUND");
        assertThat(tpp(TPP_CONSENTS + "/" + consent + "/accounts/" + UUID.randomUUID() + "/balance", TestTokens.TPP))
                .hasStatus(HttpStatus.NOT_FOUND).bodyJson().extractingPath("$.errorCode")
                .isEqualTo("ACCOUNT_NOT_FOUND");
    }

    @Test
    void accountServiceDown_isServiceUnavailable() {
        String consent = authorisedConsent();
        ledger.goDown();

        assertThat(tpp(TPP_CONSENTS + "/" + consent + "/accounts/" + firstAccount + "/balance", TestTokens.TPP))
                .hasStatus(HttpStatus.SERVICE_UNAVAILABLE).bodyJson().extractingPath("$.errorCode")
                .isEqualTo("ACCOUNT_SERVICE_UNAVAILABLE");
    }

    @ParameterizedTest
    @ValueSource(strings = {"page=-1", "size=0", "size=101", "size=many"})
    void invalidPages_areBadRequests(String query) {
        String consent = authorisedConsent();

        assertThat(tpp(TPP_CONSENTS + "/" + consent + "/accounts/" + firstAccount + "/transactions?" + query,
                TestTokens.TPP)).hasStatus(HttpStatus.BAD_REQUEST).bodyJson().extractingPath("$.errorCode")
                .isEqualTo("INVALID_REQUEST");
    }

    /** Only third parties read account information; the customer has their own channel, staff have none here. */
    @Test
    void customerOrStaffToken_isForbidden() {
        String accountsPath = TPP_CONSENTS + "/" + authorisedConsent() + "/accounts";

        assertThat(mvc.get().uri(accountsPath).header(HttpHeaders.AUTHORIZATION,
                TestTokens.bearer(TestTokens.customer(TestTokens.CUSTOMER)))).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.get().uri(accountsPath).header(HttpHeaders.AUTHORIZATION,
                TestTokens.bearer(TestTokens.staff()))).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.get().uri(accountsPath)).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    private String authorisedConsent() {
        MvcTestResult requested = mvc.post().uri(TPP_CONSENTS)
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(TestTokens.tpp(TestTokens.TPP)))
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"customerId": "%s", "scopes": ["ACCOUNT_INFORMATION"], "accountIds": ["%s", "%s"],
                         "validUntil": "2027-01-01T00:00:00Z"}
                        """.formatted(TestTokens.CUSTOMER, firstAccount, secondAccount)).exchange();
        String consent = requested.getResponse().getHeader(HttpHeaders.LOCATION)
                .substring(TPP_CONSENTS.length() + 1);
        customer(mvc.post(), CUSTOMER_CONSENTS + "/" + consent + "/authorisation");
        return consent;
    }

    private MvcTestResult tpp(String path, String tpp) {
        return mvc.get().uri(path).header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(TestTokens.tpp(tpp)))
                .exchange();
    }

    private static void customer(MockMvcTester.MockMvcRequestBuilder request, String path) {
        request.uri(path).header(HttpHeaders.AUTHORIZATION,
                TestTokens.bearer(TestTokens.customer(TestTokens.CUSTOMER))).exchange();
    }
}
