package io.github.egeozdemirr.corebank.account.infrastructure.persistence;

import io.github.egeozdemirr.corebank.account.application.PageQuery;
import io.github.egeozdemirr.corebank.account.application.PageResult;
import io.github.egeozdemirr.corebank.account.application.port.AccountListing;
import io.github.egeozdemirr.corebank.account.application.port.AccountLocker;
import io.github.egeozdemirr.corebank.account.application.port.AccountReader;
import io.github.egeozdemirr.corebank.account.application.port.AccountWriter;
import io.github.egeozdemirr.corebank.account.domain.account.Account;
import io.github.egeozdemirr.corebank.account.domain.account.AccountId;
import io.github.egeozdemirr.corebank.account.domain.account.AccountType;
import io.github.egeozdemirr.corebank.account.domain.account.CustomerId;
import io.github.egeozdemirr.corebank.account.domain.exception.AccountNotFoundException;
import io.github.egeozdemirr.corebank.account.domain.identity.Iban;
import io.github.egeozdemirr.corebank.account.infrastructure.crypto.BlindIndex;
import io.github.egeozdemirr.corebank.account.infrastructure.crypto.FieldCipher;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.util.Currency;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;

@Repository
class JpaAccountStore implements AccountReader, AccountWriter, AccountLocker, AccountListing {

    private final AccountJpaRepository repository;
    private final EntityManager entityManager;
    private final FieldCipher cipher;
    private final BlindIndex tcknIndex;

    JpaAccountStore(AccountJpaRepository repository, EntityManager entityManager, FieldCipher cipher,
                    BlindIndex tcknIndex) {
        this.repository = repository;
        this.entityManager = entityManager;
        this.cipher = cipher;
        this.tcknIndex = tcknIndex;
    }

    @Override
    public Optional<Account> findById(AccountId accountId) {
        return repository.findById(accountId.value()).map(this::toDomain);
    }

    @Override
    public Optional<Account> findByIban(Iban iban) {
        return repository.findByIban(iban.value()).map(this::toDomain);
    }

    @Override
    public Optional<Account> findFundingAccount(Currency currency) {
        return repository.findByAccountTypeAndCurrency(AccountType.FUNDING, currency.getCurrencyCode())
                .map(this::toDomain);
    }

    @Override
    public PageResult<Account> listAll(PageQuery pageQuery) {
        return toPage(repository.findAllByOrderByOpenedAtDescIdDesc(pageRequest(pageQuery)), pageQuery);
    }

    @Override
    public PageResult<Account> listOwnedBy(CustomerId customerId, PageQuery pageQuery) {
        return toPage(repository.findByCustomerIdOrderByOpenedAtDescIdDesc(customerId.value(),
                pageRequest(pageQuery)), pageQuery);
    }

    /** Flushed at once so that a posting later in the same transaction can lock the new row. */
    @Override
    public void add(Account account) {
        repository.saveAndFlush(AccountJpaEntity.newFrom(account, cipher, tcknIndex));
    }

    /**
     * Changes the managed entity loaded earlier in this transaction; Hibernate then issues
     * {@code UPDATE ... WHERE version = ?} at flush and fails if another transaction got there first.
     */
    @Override
    public void update(Account account) {
        AccountJpaEntity entity = repository.findById(account.id().value())
                .orElseThrow(() -> new AccountNotFoundException(account.id()));
        entity.applyChangesFrom(account);
    }

    /**
     * The refresh re-reads the row with {@code SELECT ... FOR UPDATE}, so the balance is the one committed before
     * the lock was granted even if the entity was already loaded in this transaction.
     */
    @Override
    public Optional<Account> lockForPosting(AccountId accountId) {
        Optional<AccountJpaEntity> entity = repository.findById(accountId.value());
        entity.filter(candidate -> candidate.accountType().materialisesBalance())
                .ifPresent(candidate -> entityManager.refresh(candidate, LockModeType.PESSIMISTIC_WRITE));
        return entity.map(this::toDomain);
    }

    private PageResult<Account> toPage(Page<AccountJpaEntity> found, PageQuery pageQuery) {
        return new PageResult<>(found.map(this::toDomain).getContent(), pageQuery.page(), pageQuery.size(),
                found.getTotalElements());
    }

    private static PageRequest pageRequest(PageQuery pageQuery) {
        return PageRequest.of(pageQuery.page(), pageQuery.size());
    }

    private Account toDomain(AccountJpaEntity entity) {
        return entity.toDomain(cipher);
    }
}
