package io.github.egeozdemirr.corebank.generator.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.github.egeozdemirr.corebank.generator.domain.SyntheticEvent.TransferPosting;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ValueTypesTest {

    private static final Currency TRY = Currency.getInstance("TRY");
    private static final Instant OPENED_AT = Instant.parse("2026-01-05T09:00:00Z");
    private static final BigInteger NINETY_SEVEN = BigInteger.valueOf(97);

    @Test
    void money_hasTwoDecimals_roundedHalfEven_andIsPositive() {
        Money money = new Money(new BigDecimal("1000.005"), TRY);

        assertThat(money.plainAmount()).isEqualTo("1000.00");
        assertThat(money.times(new BigDecimal("0.5")).plainAmount()).isEqualTo("500.00");
        assertThat(money.isGreaterThan(new BigDecimal("999.99"))).isTrue();
        assertThatIllegalArgumentException().isThrownBy(() -> new Money(BigDecimal.ZERO, TRY));
    }

    @ParameterizedTest
    @ValueSource(longs = {0, 1, 19, 4_711, 9_999_999_999_999_999L})
    void iban_ofTheSyntheticBank_passesTheIso13616Check(long accountNumber) {
        Iban iban = Iban.of("99999", accountNumber);

        assertThat(iban.value()).hasSize(26).startsWith("TR").contains("999990");
        assertThat(remainder(iban.value())).isEqualTo(BigInteger.ONE);
    }

    @Test
    void iban_isMaskedInText_andRefusesAnotherFormat() {
        Iban iban = Iban.of("99999", 19);

        assertThat(iban.toString()).startsWith("TR").endsWith("0019").doesNotContain("99999");
        assertThatIllegalArgumentException().isThrownBy(() -> Iban.of("9999", 1));
        assertThatIllegalArgumentException().isThrownBy(() -> Iban.of("99999", -1));
        assertThatIllegalArgumentException().isThrownBy(() -> new Iban("DE89370400440532013000"));
    }

    @Test
    void userId_neverNamesASystemActor() {
        assertThatIllegalArgumentException().isThrownBy(() -> new UserId("system:approval-expiry"));
        assertThatIllegalArgumentException().isThrownBy(() -> new UserId(" "));
        assertThat(new UserId("maker")).hasToString("maker");
    }

    @Test
    void transfer_movesMoneyBetweenTwoAccounts_andItsCheckerIsNotItsMaker() {
        SyntheticAccount source = account(1);
        SyntheticAccount target = account(2);
        UserId checker = new UserId("checker");

        assertThat(posting(source, target, Optional.of(checker)).actor()).isEqualTo(checker);
        assertThat(posting(source, target, Optional.empty()).actor()).isEqualTo(source.holder());
        assertThatIllegalArgumentException().isThrownBy(() -> posting(source, source, Optional.empty()));
        assertThatIllegalArgumentException().isThrownBy(() -> posting(source, target, Optional.of(source.holder())));
    }

    @Test
    void account_isNamedByItsIdOnlyInText() {
        assertThat(account(1).toString()).doesNotContain("Sentetik").doesNotContain("TR");
    }

    @Test
    void label_namesAtLeastOneEvent_fromTheFirstToTheLast() {
        AccountId subject = new AccountId(UUID.randomUUID());
        List<EventId> events = List.of(new EventId(UUID.randomUUID()));

        assertThatIllegalArgumentException().isThrownBy(() -> new Label(UUID.randomUUID(),
                SuspiciousPattern.NEW_ACCOUNT, Expectation.SUSPICIOUS, subject, List.of(), OPENED_AT, OPENED_AT));
        assertThatIllegalArgumentException().isThrownBy(() -> new Label(UUID.randomUUID(),
                SuspiciousPattern.NEW_ACCOUNT, Expectation.SUSPICIOUS, subject, events, OPENED_AT,
                OPENED_AT.minusSeconds(1)));
    }

    private static SyntheticAccount account(long number) {
        return new SyntheticAccount(new AccountId(UUID.randomUUID()), new CustomerId(UUID.randomUUID()),
                new UserId("holder-" + number), Iban.of("99999", number), "Sentetik Kişi", TRY, OPENED_AT);
    }

    private static TransferPosting posting(SyntheticAccount source, SyntheticAccount target,
                                           Optional<UserId> checker) {
        return new TransferPosting(new EventId(UUID.randomUUID()), new CorrelationId(UUID.randomUUID()),
                new TransferId(UUID.randomUUID()), OPENED_AT.plusSeconds(60), source, target,
                new Money(BigDecimal.TEN, TRY), Channel.MOBILE, source.holder(), checker);
    }

    /** ISO 13616, computed here apart from the production code: the four first characters move to the end. */
    private static BigInteger remainder(String iban) {
        String rearranged = iban.substring(4) + iban.substring(0, 4);
        StringBuilder digits = new StringBuilder();
        for (char character : rearranged.toCharArray()) {
            digits.append(Character.isLetter(character) ? Character.getNumericValue(character) : character - '0');
        }
        return new BigInteger(digits.toString()).mod(NINETY_SEVEN);
    }
}
