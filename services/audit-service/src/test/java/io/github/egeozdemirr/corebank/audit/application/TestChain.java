package io.github.egeozdemirr.corebank.audit.application;

import io.github.egeozdemirr.corebank.audit.support.FakePayloadEncryptor;
import io.github.egeozdemirr.corebank.audit.support.FakeSubjectReader;
import io.github.egeozdemirr.corebank.audit.support.InMemoryAuditTrail;
import io.github.egeozdemirr.corebank.audit.support.InMemorySubjectIndex;
import java.time.Clock;

/** A chain recorder over fakes, for tests that are not about the subject index. */
final class TestChain {

    private TestChain() {
    }

    static AuditChainRecorder recorder(InMemoryAuditTrail trail, Clock clock) {
        return new AuditChainRecorder(trail, trail, new FakePayloadEncryptor(), new FakeSubjectReader(),
                new InMemorySubjectIndex(), clock);
    }
}
