package io.github.egeozdemirr.corebank.e2e.support;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.e2e.support.CorebankClient.Response;
import java.util.UUID;

/**
 * An account that receives payments made out to names on the synthetic sanctions lists, so its customer gets alerts
 * (R05, ADR-0031). The customer is new and has no login: a closure waits for every alert of the case's customer
 * (ADR-0032), and those of customer1, which all tests share, come from other tests too.
 */
public final class ScreenedPayee {

    private static final int CREATED = 201;
    private static final int ACCEPTED = 202;
    private static final String AMOUNT = "10.00";

    private final CorebankClient client;
    private final String customerId;
    private final Response payer;
    private final Response account;

    private ScreenedPayee(CorebankClient client, String customerId, Response payer, Response account) {
        this.client = client;
        this.customerId = customerId;
        this.payer = payer;
        this.account = account;
    }

    /** Opens the account and one of customer1 to pay from; every name, TCKN and IBAN is remembered. */
    public static ScreenedPayee open(CorebankClient client, PersonalData personalData) {
        String customerId = UUID.randomUUID().toString();
        Response payer = opened(client.openAccount(personalData.remember("Selin Sentetik Gönderen"),
                personalData.remember(SyntheticTckn.next()), "5000.00"));
        Response account = opened(client.openAccountOfCustomerWithoutLogin(customerId,
                personalData.remember("Nazlı Sentetik Alan"), personalData.remember(SyntheticTckn.next())));
        personalData.remember(payer.text("iban"));
        personalData.remember(account.text("iban"));
        return new ScreenedPayee(client, customerId, payer, account);
    }

    private static Response opened(Response account) {
        assertThat(account.status()).as(account.body().toString()).isEqualTo(CREATED);
        return account;
    }

    public String customerId() {
        return customerId;
    }

    public String iban() {
        return account.text("iban");
    }

    /** Pays the account under the given beneficiary name and returns the transfer's id. */
    public String receivePaymentFor(String beneficiaryName) {
        Response transfer = client.createTransfer(payer.text("accountId"), iban(), beneficiaryName, AMOUNT);
        assertThat(transfer.status()).as(transfer.body().toString()).isIn(CREATED, ACCEPTED);
        return transfer.text("transferId");
    }
}
