package io.github.egeozdemirr.corebank.openbanking.infrastructure.grpc;

import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.AccountStatus;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.CustomerAccount;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.GetCustomerAccountRequest;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.LedgerServiceGrpc;
import io.github.egeozdemirr.corebank.openbanking.application.AccountDirectoryUnavailableException;
import io.github.egeozdemirr.corebank.openbanking.application.Iban;
import io.github.egeozdemirr.corebank.openbanking.application.OwnedAccount;
import io.github.egeozdemirr.corebank.openbanking.application.port.AccountDirectory;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.util.Currency;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Asks account-service's {@code GetCustomerAccount} whose an account is, whether it is open, and its IBAN and
 * currency (ADR-0026). The answer is used for the request at hand only: never stored, and the IBAN never logged.
 * NOT_FOUND means there is no such customer account; any other failure means the question could not be answered, and
 * the ERROR line names only the status code.
 */
@Component
class GrpcAccountDirectory implements AccountDirectory {

    private static final Logger LOG = LoggerFactory.getLogger(GrpcAccountDirectory.class);

    private final LedgerServiceGrpc.LedgerServiceBlockingStub accountService;
    private final AccountServiceProperties properties;

    GrpcAccountDirectory(LedgerServiceGrpc.LedgerServiceBlockingStub accountService,
                         AccountServiceProperties properties) {
        this.accountService = accountService;
        this.properties = properties;
    }

    @Override
    public Optional<OwnedAccount> find(AccountId id) {
        try {
            CustomerAccount account = accountService
                    .withDeadlineAfter(properties.callDeadline().toMillis(), TimeUnit.MILLISECONDS)
                    .getCustomerAccount(GetCustomerAccountRequest.newBuilder()
                            .setAccountId(id.value().toString()).build());
            return ownedAccount(id, account);
        } catch (StatusRuntimeException failure) {
            if (failure.getStatus().getCode() == Status.Code.NOT_FOUND) {
                return Optional.empty();
            }
            LOG.error("Account lookup failed: status={}", failure.getStatus().getCode());
            throw new AccountDirectoryUnavailableException(failure);
        }
    }

    /** An account whose owner account-service does not name cannot be confirmed as anyone's. */
    private static Optional<OwnedAccount> ownedAccount(AccountId id, CustomerAccount account) {
        if (account.getCustomerId().isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new OwnedAccount(id, new CustomerId(UUID.fromString(account.getCustomerId())),
                account.getStatus() == AccountStatus.ACCOUNT_STATUS_ACTIVE, new Iban(account.getIban()),
                Currency.getInstance(account.getCurrency())));
    }
}
