package io.github.egeozdemirr.corebank.transfer.infrastructure.idempotency;

import jakarta.servlet.http.HttpServletRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionExecution;
import org.springframework.transaction.TransactionExecutionListener;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * Marks the current HTTP request when one of its transactions commits. A request that fails with a 5xx after a
 * commit has changed something, so its idempotency key must not be released (ADR-0006). Spring Boot registers every
 * {@link TransactionExecutionListener} bean with the transaction manager.
 */
@Component
class CommitTracker implements TransactionExecutionListener {

    private static final String COMMITTED = CommitTracker.class.getName() + ".committed";

    @Override
    public void afterCommit(TransactionExecution transaction, @Nullable Throwable commitFailure) {
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        if (commitFailure == null && request != null) {
            request.setAttribute(COMMITTED, Boolean.TRUE, RequestAttributes.SCOPE_REQUEST);
        }
    }

    static boolean committedDuring(HttpServletRequest request) {
        return Boolean.TRUE.equals(request.getAttribute(COMMITTED));
    }
}
