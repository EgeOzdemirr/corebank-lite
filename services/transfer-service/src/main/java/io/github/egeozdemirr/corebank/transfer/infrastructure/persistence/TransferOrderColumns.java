package io.github.egeozdemirr.corebank.transfer.infrastructure.persistence;

import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import io.github.egeozdemirr.corebank.transfer.domain.account.AccountId;
import io.github.egeozdemirr.corebank.transfer.domain.account.AccountReference;
import io.github.egeozdemirr.corebank.transfer.domain.identity.Iban;
import io.github.egeozdemirr.corebank.transfer.domain.money.Currencies;
import io.github.egeozdemirr.corebank.transfer.domain.money.Money;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.BeneficiaryName;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.InitiatingClient;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferChannel;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferOrder;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import io.github.egeozdemirr.corebank.transfer.infrastructure.crypto.ProtectedColumn;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import java.math.BigDecimal;
import java.util.Currency;
import java.util.UUID;

/**
 * The immutable order of a transfer; written once, never updated. Both IBANs and the beneficiary name are stored only
 * as ciphertext bound to the transfer's row (ADR-0014).
 */
@Embeddable
class TransferOrderColumns {

    @Column(name = "source_account_id", nullable = false, updatable = false)
    private UUID sourceAccountId;

    @Column(name = "source_iban_ciphertext", nullable = false, updatable = false)
    private byte[] sourceIbanCiphertext;

    @Column(name = "target_account_id", nullable = false, updatable = false)
    private UUID targetAccountId;

    @Column(name = "target_iban_ciphertext", nullable = false, updatable = false)
    private byte[] targetIbanCiphertext;

    @Column(name = "beneficiary_name_ciphertext", nullable = false, updatable = false)
    private byte[] beneficiaryNameCiphertext;

    @Column(nullable = false, updatable = false, precision = 19, scale = Money.SCALE)
    private BigDecimal amount;

    @Column(nullable = false, updatable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 32)
    private TransferChannel channel;

    @Column(name = "maker_user_id", nullable = false, updatable = false, length = 64)
    private String makerUserId;

    @Column(name = "initiating_client", updatable = false, length = 64)
    private String initiatingClient;

    protected TransferOrderColumns() {
        // required by JPA
    }

    static TransferOrderColumns from(TransferOrder order, UUID transferId, FieldCipher cipher) {
        TransferOrderColumns columns = new TransferOrderColumns();
        columns.sourceAccountId = order.source().accountId().value();
        columns.sourceIbanCiphertext = cipher.encrypt(order.source().iban().value(),
                ProtectedColumn.TRANSFER_SOURCE_IBAN, transferId);
        columns.targetAccountId = order.target().accountId().value();
        columns.targetIbanCiphertext = cipher.encrypt(order.target().iban().value(),
                ProtectedColumn.TRANSFER_TARGET_IBAN, transferId);
        columns.beneficiaryNameCiphertext = cipher.encrypt(order.beneficiaryName().value(),
                ProtectedColumn.TRANSFER_BENEFICIARY_NAME, transferId);
        columns.amount = order.amount().amount();
        columns.currency = order.amount().currency().getCurrencyCode();
        columns.channel = order.channel();
        columns.makerUserId = order.maker().value();
        columns.initiatingClient = order.initiatingClient().map(InitiatingClient::clientId).orElse(null);
        return columns;
    }

    /** Both accounts carry the transfer's currency: TransferOrder refuses anything else. */
    TransferOrder toDomain(UUID transferId, FieldCipher cipher) {
        Currency transferCurrency = Currencies.fromCode(currency);
        Iban sourceIban = new Iban(cipher.decrypt(sourceIbanCiphertext, ProtectedColumn.TRANSFER_SOURCE_IBAN,
                transferId));
        Iban targetIban = new Iban(cipher.decrypt(targetIbanCiphertext, ProtectedColumn.TRANSFER_TARGET_IBAN,
                transferId));
        BeneficiaryName beneficiaryName = new BeneficiaryName(cipher.decrypt(beneficiaryNameCiphertext,
                ProtectedColumn.TRANSFER_BENEFICIARY_NAME, transferId));
        return new TransferOrder(
                new AccountReference(new AccountId(sourceAccountId), sourceIban, transferCurrency),
                new AccountReference(new AccountId(targetAccountId), targetIban, transferCurrency),
                beneficiaryName, Money.of(amount, transferCurrency), channel, new UserId(makerUserId),
                initiatingClient == null ? null : new InitiatingClient(initiatingClient));
    }
}
