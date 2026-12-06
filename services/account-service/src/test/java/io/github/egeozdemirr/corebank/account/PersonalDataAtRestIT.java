package io.github.egeozdemirr.corebank.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.account.application.OpenAccountCommand;
import io.github.egeozdemirr.corebank.account.application.OpenAccountService;
import io.github.egeozdemirr.corebank.account.application.port.AccountReader;
import io.github.egeozdemirr.corebank.account.domain.account.Account;
import io.github.egeozdemirr.corebank.account.domain.account.CustomerId;
import io.github.egeozdemirr.corebank.account.domain.account.CustomerOwner;
import io.github.egeozdemirr.corebank.account.domain.account.HolderName;
import io.github.egeozdemirr.corebank.account.domain.identity.Tckn;
import io.github.egeozdemirr.corebank.account.infrastructure.context.AuthenticatedActorExtension;
import io.github.egeozdemirr.corebank.account.infrastructure.crypto.BlindIndex;
import io.github.egeozdemirr.corebank.account.infrastructure.crypto.FieldCipher;
import io.github.egeozdemirr.corebank.account.infrastructure.crypto.FieldProtectionException;
import io.github.egeozdemirr.corebank.account.infrastructure.crypto.ProtectedColumn;
import io.github.egeozdemirr.corebank.account.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.account.support.SyntheticData;
import io.github.egeozdemirr.corebank.account.support.TestAccounts;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/** What the database holds of a holder's personal data: ciphertext bound to the row and a blind index (ADR-0014). */
@SpringBootTest
@ExtendWith(AuthenticatedActorExtension.class)
@Import(PostgresContainerConfiguration.class)
class PersonalDataAtRestIT {

    /** True when the UTF-8 bytes of :value appear in neither the column nor the row's text form. */
    private static final String NOT_IN_ROW = """
            SELECT position(convert_to(:value, 'UTF8') IN holder_name_ciphertext) = 0
               AND COALESCE(position(convert_to(:value, 'UTF8') IN holder_tckn_ciphertext), 0) = 0
               AND position(:value IN CAST(row_to_json(account) AS TEXT)) = 0
              FROM account WHERE id = :id
            """;

    @Autowired
    private OpenAccountService openAccountService;

    @Autowired
    private AccountReader accountReader;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private FieldCipher cipher;

    @Autowired
    private BlindIndex tcknIndex;

    @Test
    void openedAccount_storesTheHoldersNameAndTcknOnlyEncrypted() {
        String holderName = SyntheticData.fullName();
        String tckn = SyntheticData.tckn();

        Account account = open(CustomerId.newId(), holderName, tckn);

        assertThat(notInRow(account, holderName)).isTrue();
        assertThat(notInRow(account, tckn)).isTrue();
        Map<String, Object> row = rawRow(account);
        assertThat(cipher.decrypt((byte[]) row.get("holder_name_ciphertext"), ProtectedColumn.ACCOUNT_HOLDER_NAME,
                account.id().value())).isEqualTo(holderName);
        assertThat(cipher.decrypt((byte[]) row.get("holder_tckn_ciphertext"), ProtectedColumn.ACCOUNT_HOLDER_TCKN,
                account.id().value())).isEqualTo(tckn);
        assertThat((byte[]) row.get("holder_tckn_index")).isEqualTo(tcknIndex.of(tckn));
    }

    @Test
    void storedAccount_readsBackWithTheHoldersNameAndTckn() {
        String holderName = SyntheticData.fullName();
        String tckn = SyntheticData.tckn();
        Account account = open(CustomerId.newId(), holderName, tckn);

        CustomerOwner owner = (CustomerOwner) accountReader.findById(account.id()).orElseThrow().owner();

        assertThat(owner.holderName().value()).isEqualTo(holderName);
        assertThat(owner.tckn().value()).isEqualTo(tckn);
    }

    @Test
    void accountsWithTheSameTckn_shareTheBlindIndexAndAreFoundByIt() {
        String tckn = SyntheticData.tckn();
        CustomerId customer = CustomerId.newId();
        Account first = open(customer, SyntheticData.fullName(), tckn);
        Account second = open(customer, SyntheticData.fullName(), tckn);

        List<UUID> found = jdbcClient.sql("SELECT id FROM account WHERE holder_tckn_index = :index ORDER BY id")
                .param("index", tcknIndex.of(tckn))
                .query(UUID.class).list();

        assertThat(found).containsExactlyInAnyOrder(first.id().value(), second.id().value());
    }

    /** A ciphertext moved to another row does not decrypt there: the row cannot borrow another holder's data. */
    @Test
    void holderNameCopiedFromAnotherRow_cannotBeRead() {
        Account source = open(CustomerId.newId(), SyntheticData.fullName(), SyntheticData.tckn());
        Account target = open(CustomerId.newId(), SyntheticData.fullName(), SyntheticData.tckn());
        byte[] original = (byte[]) rawRow(target).get("holder_name_ciphertext");
        copyHolderName(source.id().value(), target.id().value());
        try {
            assertThatThrownBy(() -> accountReader.findById(target.id()))
                    .isInstanceOf(FieldProtectionException.class)
                    .hasMessageContaining("account.holder_name of row " + target.id().value());
        } finally {
            jdbcClient.sql("UPDATE account SET holder_name_ciphertext = :original WHERE id = :id")
                    .param("original", original).param("id", target.id().value()).update();
        }
    }

    @Test
    void plaintextColumns_noLongerExist() {
        List<String> columns = jdbcClient.sql("""
                        SELECT table_name || '.' || column_name FROM information_schema.columns
                         WHERE table_name IN ('account', 'outbox_event')
                        """)
                .query(String.class).list();

        assertThat(columns).doesNotContain("account.holder_name", "account.holder_tckn", "outbox_event.payload")
                .contains("account.holder_name_ciphertext", "account.holder_tckn_ciphertext",
                        "account.holder_tckn_index", "outbox_event.payload_ciphertext");
    }

    /** The seeded funding accounts were encrypted by the V9 migration on this fresh database. */
    @Test
    void seededFundingAccount_isEncryptedAndReadable() {
        Account funding = accountReader.findFundingAccount(TestAccounts.TRY).orElseThrow();

        assertThat(funding.owner().holderName().value()).isEqualTo("CoreBank Lite Funding TRY");
        assertThat(notInRow(funding, "CoreBank")).isTrue();
    }

    private Account open(CustomerId customer, String holderName, String tckn) {
        return openAccountService.open(new OpenAccountCommand(customer, new HolderName(holderName), new Tckn(tckn),
                TestAccounts.TRY, TestAccounts.money("10.00")));
    }

    private boolean notInRow(Account account, String value) {
        return Boolean.TRUE.equals(jdbcClient.sql(NOT_IN_ROW)
                .param("value", value).param("id", account.id().value())
                .query(Boolean.class).single());
    }

    private Map<String, Object> rawRow(Account account) {
        return jdbcClient.sql("""
                        SELECT holder_name_ciphertext, holder_tckn_ciphertext, holder_tckn_index
                          FROM account WHERE id = :id
                        """)
                .param("id", account.id().value())
                .query().singleRow();
    }

    private void copyHolderName(UUID from, UUID to) {
        jdbcClient.sql("""
                        UPDATE account SET holder_name_ciphertext =
                               (SELECT holder_name_ciphertext FROM account WHERE id = :from)
                         WHERE id = :to
                        """)
                .param("from", from).param("to", to).update();
    }
}
