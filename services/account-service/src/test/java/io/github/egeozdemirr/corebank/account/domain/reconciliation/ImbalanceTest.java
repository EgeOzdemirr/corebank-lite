package io.github.egeozdemirr.corebank.account.domain.reconciliation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.account.domain.account.AccountId;
import io.github.egeozdemirr.corebank.account.domain.exception.CurrencyMismatchException;
import io.github.egeozdemirr.corebank.account.domain.ledger.PostingId;
import io.github.egeozdemirr.corebank.account.domain.money.Money;
import java.util.Currency;
import java.util.List;
import org.junit.jupiter.api.Test;

class ImbalanceTest {

    private static final Currency TRY = Currency.getInstance("TRY");
    private static final Currency USD = Currency.getInstance("USD");

    @Test
    void accountImbalance_comparesTheStoredBalanceWithTheLedger() {
        AccountId account = AccountId.newId();

        Imbalance imbalance = Imbalance.ofAccount(account, Money.of("100.00", TRY), Money.of("101.50", TRY));

        assertThat(imbalance.check()).isEqualTo(ImbalanceCheck.ACCOUNT_BALANCE);
        assertThat(imbalance.subject()).isEqualTo(account.value().toString());
        assertThat(imbalance.expected()).isEqualTo(Money.of("100.00", TRY));
        assertThat(imbalance.recorded()).isEqualTo(Money.of("101.50", TRY));
        assertThat(imbalance.difference()).isEqualTo(Money.of("1.50", TRY));
    }

    @Test
    void currencyImbalance_expectsZeroAndNamesTheCurrency() {
        Imbalance imbalance = Imbalance.ofCurrency(Money.of("-0.60", USD));

        assertThat(imbalance.check()).isEqualTo(ImbalanceCheck.CURRENCY_TOTAL);
        assertThat(imbalance.subject()).isEqualTo("USD");
        assertThat(imbalance.expected()).isEqualTo(Money.zero(USD));
        assertThat(imbalance.difference()).isEqualTo(Money.of("-0.60", USD));
    }

    @Test
    void postingImbalance_expectsZeroAndNamesThePosting() {
        PostingId posting = PostingId.newId();

        Imbalance imbalance = Imbalance.ofPosting(posting, Money.of("0.01", TRY));

        assertThat(imbalance.check()).isEqualTo(ImbalanceCheck.POSTING_TOTAL);
        assertThat(imbalance.subject()).isEqualTo(posting.value().toString());
        assertThat(imbalance.expected()).isEqualTo(Money.zero(TRY));
    }

    @Test
    void imbalanceWithoutDifference_isAProgrammingError() {
        assertThatThrownBy(() -> Imbalance.ofAccount(AccountId.newId(), Money.of("5", TRY), Money.of("5.00", TRY)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Imbalance.ofCurrency(Money.zero(TRY))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void imbalanceAcrossCurrencies_isRefused() {
        assertThatThrownBy(() -> Imbalance.ofAccount(AccountId.newId(), Money.of("5", TRY), Money.of("6", USD)))
                .isInstanceOf(CurrencyMismatchException.class);
    }

    @Test
    void counts_arePerCheck() {
        List<Imbalance> imbalances = List.of(
                Imbalance.ofAccount(AccountId.newId(), Money.of("1", TRY), Money.of("2", TRY)),
                Imbalance.ofAccount(AccountId.newId(), Money.of("1", TRY), Money.of("3", TRY)),
                Imbalance.ofPosting(PostingId.newId(), Money.of("1", TRY)));

        ImbalanceCounts counts = ImbalanceCounts.of(imbalances);

        assertThat(counts).isEqualTo(new ImbalanceCounts(2, 0, 1));
        assertThat(counts.of(ImbalanceCheck.ACCOUNT_BALANCE)).isEqualTo(2);
        assertThat(counts.of(ImbalanceCheck.CURRENCY_TOTAL)).isZero();
        assertThat(counts.of(ImbalanceCheck.POSTING_TOTAL)).isEqualTo(1);
        assertThat(counts.total()).isEqualTo(3);
    }

    @Test
    void negativeCounts_areRefused() {
        assertThatThrownBy(() -> new ImbalanceCounts(0, -1, 0)).isInstanceOf(IllegalArgumentException.class);
    }
}
