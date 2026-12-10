package io.github.egeozdemirr.corebank.transfer.domain.exception;

import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.SOURCE_IBAN;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.TRY;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.USD;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.money;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.transfer.domain.account.AccountId;
import io.github.egeozdemirr.corebank.transfer.domain.identity.Iban;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalId;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalStatus;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferChannel;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferStatus;
import java.time.Duration;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Error codes are part of the API: clients branch on them and the API layer maps categories to HTTP statuses.
 * Changing a code or a category must be a deliberate change of this list.
 */
class DomainExceptionCodesTest {

    static Stream<Arguments> everyTransferException() {
        TransferId transferId = TransferId.newId();
        AccountId accountId = new AccountId(UUID.randomUUID());
        ReversalId reversalId = ReversalId.newId();
        return Stream.of(
                Arguments.of(new InvalidAmountException("zero"), ErrorCategory.INVALID_INPUT, "INVALID_AMOUNT"),
                Arguments.of(new CurrencyMismatchException(TRY, USD), ErrorCategory.INVALID_INPUT,
                        "CURRENCY_MISMATCH"),
                Arguments.of(new UnsupportedCurrencyException("XYZ"), ErrorCategory.INVALID_INPUT,
                        "UNSUPPORTED_CURRENCY"),
                Arguments.of(new InvalidIbanException(), ErrorCategory.INVALID_INPUT, "INVALID_IBAN"),
                Arguments.of(new InvalidUserIdException(), ErrorCategory.INVALID_INPUT, "INVALID_USER_ID"),
                Arguments.of(new InvalidBeneficiaryNameException("blank"), ErrorCategory.INVALID_INPUT,
                        "INVALID_BENEFICIARY_NAME"),
                Arguments.of(new SameAccountTransferException(accountId),
                        ErrorCategory.INVALID_INPUT, "SAME_ACCOUNT_TRANSFER"),
                Arguments.of(new SingleTransactionLimitExceededException(money("2.00"), money("1.00")),
                        ErrorCategory.RULE_VIOLATION, "SINGLE_TRANSACTION_LIMIT_EXCEEDED"),
                Arguments.of(new DailyLimitExceededException(money("2.00"), money("1.00")),
                        ErrorCategory.RULE_VIOLATION, "DAILY_LIMIT_EXCEEDED"),
                Arguments.of(new MakerCannotApproveException(transferId), ErrorCategory.RULE_VIOLATION,
                        "MAKER_CANNOT_APPROVE"),
                Arguments.of(new InvalidStateTransitionException(transferId, TransferStatus.POSTED,
                        TransferStatus.APPROVED), ErrorCategory.CONFLICT, "INVALID_STATE_TRANSITION"),
                Arguments.of(new MakerCannotRejectException(transferId), ErrorCategory.RULE_VIOLATION,
                        "MAKER_CANNOT_REJECT"),
                Arguments.of(new ApprovalExpiredException(transferId), ErrorCategory.CONFLICT, "APPROVAL_EXPIRED"),
                Arguments.of(new TransferNotFoundException(transferId), ErrorCategory.NOT_FOUND,
                        "TRANSFER_NOT_FOUND"),
                Arguments.of(new AccountNotFoundException(accountId), ErrorCategory.NOT_FOUND, "ACCOUNT_NOT_FOUND"),
                Arguments.of(new AccountNotFoundException(new Iban(SOURCE_IBAN)), ErrorCategory.NOT_FOUND,
                        "ACCOUNT_NOT_FOUND"),
                Arguments.of(new SourceAccountNotOwnedException(accountId), ErrorCategory.FORBIDDEN,
                        "SOURCE_ACCOUNT_NOT_OWNED"),
                Arguments.of(new CustomerIdentityRequiredException(), ErrorCategory.FORBIDDEN,
                        "CUSTOMER_IDENTITY_REQUIRED"),
                Arguments.of(new ChannelNotAllowedException(TransferChannel.OPEN_BANKING), ErrorCategory.INVALID_INPUT,
                        "CHANNEL_NOT_ALLOWED"),
                Arguments.of(new PaymentIdConflictException(), ErrorCategory.CONFLICT, "PAYMENT_ID_CONFLICT"),
                Arguments.of(new AccountNotActiveException(accountId), ErrorCategory.RULE_VIOLATION,
                        "ACCOUNT_NOT_ACTIVE"),
                Arguments.of(new TransferNotReversibleException(transferId, TransferStatus.REVERSED),
                        ErrorCategory.CONFLICT, "TRANSFER_NOT_REVERSIBLE"),
                Arguments.of(new ReversalWindowClosedException(transferId, Duration.ofDays(30)),
                        ErrorCategory.RULE_VIOLATION, "REVERSAL_WINDOW_CLOSED"),
                Arguments.of(new RequesterCannotDecideReversalException(reversalId), ErrorCategory.RULE_VIOLATION,
                        "REQUESTER_CANNOT_DECIDE_REVERSAL"),
                Arguments.of(new OriginalCheckerCannotDecideReversalException(reversalId),
                        ErrorCategory.RULE_VIOLATION, "ORIGINAL_CHECKER_CANNOT_DECIDE_REVERSAL"),
                Arguments.of(new InvalidReversalTransitionException(reversalId, ReversalStatus.POSTED,
                        ReversalStatus.APPROVED), ErrorCategory.CONFLICT, "INVALID_REVERSAL_TRANSITION"),
                Arguments.of(new ReversalAlreadyActiveException(transferId), ErrorCategory.CONFLICT,
                        "REVERSAL_ALREADY_ACTIVE"),
                Arguments.of(new ReversalAlreadyActiveException(transferId, new IllegalStateException("index")),
                        ErrorCategory.CONFLICT, "REVERSAL_ALREADY_ACTIVE"),
                Arguments.of(new ReversalNotFoundException(reversalId), ErrorCategory.NOT_FOUND, "REVERSAL_NOT_FOUND"));
    }

    @ParameterizedTest(name = "{2}")
    @MethodSource("everyTransferException")
    void exception_hasItsStableCategoryAndCode(DomainException exception, ErrorCategory category, String code) {
        assertThat(exception.category()).isEqualTo(category);
        assertThat(exception.errorCode()).isEqualTo(code);
        assertThat(exception.getMessage()).isNotBlank().doesNotContain(SOURCE_IBAN);
    }
}
