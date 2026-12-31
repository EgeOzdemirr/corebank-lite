# AI-assisted development log

For each larger feature: what the AI was given, what it got wrong, and how a test or quality gate caught it.

## Week 1: monorepo, contracts, account-service

- **Given:** the private project guide (P1 scope), the file plan approved by the owner, and the decisions on package
  root, opening deposit, transfer schemas and gitleaks.
- **Wrong:** declared the transfer channel enum as a standalone schema with an explicit `javaType`. jsonschema2pojo
  then treated the class left over in `target/classes` as "already existing" and skipped generating it on
  incremental builds. **Caught by:** running the contracts build three times in a row (it failed every other run);
  fixed by inlining the enum.
- **Wrong:** named the HTTP filter `RequestContextFilter`, which clashes with a bean Spring MVC registers under the same
  name. **Caught by:** the `@WebMvcTest` slice failing to start; renamed to `RequestContextHeaderFilter`.
- **Wrong:** added `errorCode` to validation problem details before the base handler had created the body, so it was
  missing. **Caught by:** `AccountControllerTest` asserting `$.errorCode` on a validation error.
- **Wrong:** asserted on the top-level exception message for a commit-time database error; the trigger message is in
  the root cause. **Caught by:** `LedgerIntegrityIT`.
- **Quality gates that pushed back:** SpotBugs flagged a response record exposing a mutable list (now copied
  defensively); PMD flagged a field that could be final (`Account.status`).

## Week 2: transfer-service, state machine, Redis idempotency, limits

- **Given:** the private project guide (week 2 scope), the PR split and file plans approved by the owner, and the
  owner's decisions on gRPC, hot-account locking, unknown posting outcomes (HTTP 202, transfer stays `APPROVED`),
  idempotency key release, daily limit scope and ports.
- **Wrong (week 1 code):** the append-only guard on `ledger_entry` was a row-level `UPDATE`/`DELETE` trigger only, so
  `TRUNCATE ledger_entry` (and `TRUNCATE account CASCADE`) emptied the ledger. **Caught by:** reviewing the triggers
  while writing ADR-0002; two new `LedgerIntegrityIT` tests failed against the old schema and pass with the V3
  statement-level `BEFORE TRUNCATE` trigger.
- **Hot funding account (ADR-0003):** the red test came first and measured the week 1 design (20 of 200 parallel
  openings succeeded, 180 got HTTP 409). **Wrong:** the first version of the fix added an `Account.materialisesBalance()`
  shortcut on top of the new accessors and a nullable assignment in the JPA entity. **Caught by:** PMD
  (`TooManyMethods`, `NullAssignment`); the aggregate now exposes `materialisedBalance()` as an `Optional`.
- **Wrong:** a bulk rename of that shortcut produced a lambda parameter that shadowed a local variable in a test fake.
  **Caught by:** the compiler on the next build. **Wrong:** the concurrency test caught `RuntimeException`.
  **Caught by:** Checkstyle `IllegalCatch`; it now catches only data access, transaction and domain exceptions, so an
  unexpected error fails the test.
- **Checked rather than assumed:** the ADR first said `SELECT ... FOR UPDATE`; SQL logging showed Hibernate emits
  `FOR NO KEY UPDATE` on PostgreSQL, and the ADR explains why that is the better lock here.
- **Transfer event contracts:** no gate pushback. Repeated the week 1 check of building `contracts` three times in a
  row without `clean`; the generated `TransferRequested*` and `TransferFailed*` classes were present every time.
- **gRPC posting API (ADR-0004):** **Wrong:** kept the ArchUnit rule "only the outbox knows `contracts..`", which
  also matched the new gRPC stubs. **Caught by:** `ArchitectureTest`; split into one rule for event contracts and one
  for gRPC contracts. **Wrong:** an `EnumMap` for the status mapping. **Caught by:** PMD `UseConcurrentHashMap`;
  replaced by an immutable `Map.of`. SpotBugs flagged 23 issues in protoc output, which is now excluded like the
  generated event DTOs.
- **Checked rather than assumed:** the parallel-retry test passed on the first run, so its power was checked by a
  mutation (the posting claim always succeeding): three `LedgerGrpcServiceIT` tests failed, then the code was restored.
- **Wrong:** used `Clock.systemUTC()` as is. A retried `PostTransfer` returned `posted_at` read back from PostgreSQL
  (microseconds) while the first call returned the in-memory instant. **Caught by:** CI only: on Linux the JDK clock
  has nanosecond digits (`.217269213` vs `.217269000`), on macOS it has microseconds (measured: 0 of 100,000 instants
  with finer digits), so the local run could never fail. Fixed at the source with a microsecond `Clock.tick`; the
  regression test uses a fixed clock with nanoseconds so it fails on every platform, and a new ArchUnit rule makes the
  injected `Clock` the only source of time. **Lesson:** a test that depends on platform behaviour needs an input that
  forces the behaviour, not the platform's default.
- **Review follow-ups on the gRPC PR:** each new test was checked for power by a temporary mutation: moving the
  posting claim into its own transaction fails all `LedgerGrpcServiceIT` tests (the deferred trigger refuses a header
  without lines), and enabling reflection by default fails `reflection_isOffByDefault`. The error table in ADR-0004
  is backed by an end-to-end test for every row a transfer can reach.
- **Transfer domain (week 2, PR 5):** **Wrong:** the first state machine was a `switch` with `||` conditions and
  `Transfer.restore` took seven parameters. **Caught by:** Checkstyle (`CyclomaticComplexity`, `ParameterNumber`);
  the state machine is now one table of allowed steps, and persistence goes through a `TransferSnapshot`. **Wrong:**
  a first draft of a Javadoc contradicted itself about the Istanbul day boundary. **Caught by:** reading the diff
  before running the build; `BusinessCalendarTest` pins the 21:00 UTC boundary. **Wrong:** after a temporary
  ArchUnit violation, `git checkout` was used to undo it on a file that was not yet tracked, so the revert silently
  did nothing. **Caught by:** checking the file afterwards; untracked files are now restored by reversing the edit.
- **Transfer service API (week 2, PR 6):** **Wrong:** `FailureReason` declared its public constants before the
  private pattern their constructor uses; in a record that order would throw at class initialisation. **Caught by:**
  review before the first build; the pattern now comes first, with a comment. **Wrong:** `reject` and
  `expireApproval` first relied on the state machine for "-> FAILED", which APPROVED also allows, so an approved
  transfer could have been rejected. **Caught by:** review; both now require PENDING_APPROVAL, and
  `rejection_isOnlyPossibleWhilePending` covers it. **Wrong:** the first `TransferRecorder.save` released the daily
  limit whenever the status *was* FAILED instead of when it *became* FAILED. **Caught by:** review; the release now
  compares the status before and after.
- **Quality gates that pushed back:** Checkstyle (`ReturnCount` in the outcome classifier, `double` for the retry
  multiplier - now a `BigDecimal` converted only at the call), PMD (`TooManyFields` on the entity - split into
  embeddables like the aggregate; `NullAssignment`; `PreserveStackTrace`), SpotBugs (`EI_EXPOSE_REP2` on injected
  collaborators that are not called `*Service`). A bulk rename turned an import into `import CustomerAccount;`; the
  compiler caught it.
- **Checked rather than assumed:** a smoke run with both services on a fresh PostgreSQL (created by the new init
  script) and gRPC over the real network: below-threshold transfer 201 POSTED, above-threshold 202 then 200 POSTED
  after another user's approval, the maker's own approval 422, an approval beyond the balance 200 FAILED
  `INSUFFICIENT_FUNDS` with the limit given back, ledger total 0.
- **Log review before merging PR 6 (owner's request):** **Wrong:** two WARN lines in the gRPC gateway logged the
  whole `Status` (its free-text description and cause) or the exception with its stack trace, and an unexpected error
  logged a stack trace whose PostgreSQL part copied the whole failing row ("Failing row contains (... IBAN ...,
  beneficiary name ...)"). **Caught by:** two red tests, one capturing the log output of a status whose description
  holds an IBAN, a name and a TCKN, one asserting that a constraint violation on `transfer` does not carry the row.
  **Fixed:** log lines carry `transferId`, `postingId`, status and codes only, and the PostgreSQL driver runs with
  `logServerErrorDetail=false`.
- **account-service follow-up (same KVKK gap):** the week 1 configuration let PostgreSQL's "Failing row contains (...)"
  detail into exceptions, and the `account` row holds the TCKN, the holder name and the IBAN; the HTTP and gRPC
  "unexpected error" handlers log the stack trace. **Caught by:** the transfer-service log review, then a red
  `LedgerIntegrityIT` test that showed the TCKN `10000000146` in the exception text. Fixed with
  `logServerErrorDetail=false` like transfer-service; the other account-service log lines were reviewed and carry
  domain messages only (masked IBAN, no TCKN or name).
- **Idempotency (week 2, PR 7, ADR-0006):** **Wrong:** the first two WARN and ERROR lines of the idempotency
  interceptor logged the Redis store key, which contains the client-chosen `Idempotency-Key`; its pattern allows an
  IBAN or a TCKN. **Caught by:** the log review the owner asked for after PR 6, repeated for the new lines; two red
  tests with an IBAN-shaped and a TCKN-shaped key showed both in the output. The lines now name the transfer
  resource and the status only. **Wrong:** a unit test asserted that a refused duplicate rolled back its limit
  reservation, which the in-memory fake cannot model. **Caught by:** the test failing against the fake; the
  assertion moved to `IdempotencyDatabaseGuardIT` against PostgreSQL. **Wrong:** a web test for a key reused on another
  endpoint lacked a stub for the first request. **Caught by:** the test failing on a null transfer. **Quality gates
  that pushed back:** Checkstyle (`ReturnCount`, `LineLength` in the interceptor, now split into claim-or-replay and
  finish), PMD (`AvoidDuplicateLiterals`, `PreserveStackTrace`, `UseConcurrentHashMap` on a local header map, now an
  unmodifiable collected map).
- **Checked rather than assumed:** the end-to-end tests passed on the first run, so two of them were checked by
  temporary mutations: releasing the key after every 5xx, ignoring commits, fails "5xx after a commit keeps the key"
  (the retry then reached the database guard and got 409 instead of the replayed 500); a complete script without the
  state and owner check fails the lease-expiry test (the late first request overwrote the record, 201 instead of 409).
- **Tooling mistakes:** a shell command started `cat > file` without a heredoc, so it waited on standard input until
  it was stopped and left an empty test file; the file was rewritten with the editor tool. Incremental builds twice
  ran against stale classes (JaCoCo "execution data does not match", a test compiled against an old interface),
  probably because the IDE's Java extension compiles into the same `target/`; the final checks run `clean verify`.

## Week 3: Kafka outbox relay, recovery, audit-service, notification-service

- **Given:** the private project guide (week 3 scope), the PR split and file plans approved by the owner, and the
  owner's decisions on relay ordering, ShedLock, reversal trigger, system actors, consumer group names, the DLT
  handling in audit-service and a separate e2e profile.
- **Outbox relay in account-service (PR 1):** **Wrong:** relied on Spring Boot's default Kafka producer listener,
  which logs the key and the whole message of every failed send at ERROR level; for `AccountOpened` that is the IBAN
  and the holder name. **Caught by:** reading the output of the first Kafka-outage test run. Replaced by a listener
  without contents, and `failedSends_logNoPersonalData` now fails if the payload logging comes back (checked by
  re-enabling it). **Wrong:** the first sender kept per-key queues in a `LinkedHashMap` and restored the interrupt
  flag while waiting. **Caught by:** PMD (`UseConcurrentHashMap`, `DoNotUseThreads`, `AvoidInstantiatingObjectsInLoops`);
  the sender now works on a list of queues and waits with a bounded `orTimeout().join()`. **Wrong:** a generic
  `List<CompletableFuture<?>>` from a stream did not compile (wildcard capture). **Caught by:** the compiler.
- **Checked rather than assumed:** the per-key guard against two instances was verified by a mutation: without it
  `eventHeldByAnotherInstance_holdsBackTheRestOfItsKeyButNoOtherKey` fails. An IDE writing into `target/classes` made
  two test runs fail with Eclipse's "Unresolved compilation problem" and a `ClassNotFoundException`; both disappeared
  with `clean`, so mutation runs now always start from `clean`.
- **Outbox relay in transfer-service (PR 2):** the relay was copied from account-service with only the package
  changed. **Wrong:** the copied `failedSends_logNoPersonalData` checked only that the beneficiary name and IBANs were
  absent. **Caught by:** the same mutation as in PR 1 (contents logging switched back on) left the test green: Spring
  Kafka cuts logged contents after 100 characters, and a transfer event's personal data comes later in the message.
  Both services' tests now also require that no contents are logged at all, and the mutation turns them red.
- **Approval expiry job, ShedLock and system actors (PR 3):** **Wrong:** the first `ApprovalExpiryJobIT` deleted the
  `shedlock` row before each test to start without a lock. ShedLock remembers that it already inserted the row and
  from then on only updates it, so after the delete every run silently skipped the job; the "another instance holds
  the lock" test passed for the wrong reason. **Caught by:** `finishedRun_keepsItsLockForAWhile` finding no lock row.
  The tests now release the lock by moving `lock_until` into the past, and removing `@SchedulerLock` turns two tests
  red (checked by mutation from `clean`).
- **Posting recovery job (PR 4):** **Wrong:** to let request and recovery both report a result, `recordPosting` first
  returned early for any transfer that was no longer APPROVED, which also let it silently accept an unknown outcome
  or a posting id conflict for a settled transfer. **Caught by:** the existing
  `recorder_refusesToRecordOutcomesThatChangeNothing`; the outcome is now checked before the status. **Wrong:** the
  first `PostingRecoveryJobIT` scripted account-service's answers in one shared queue, but the job posts every due
  transfer in the shared test database, so a transfer left behind by another test took the scripted answer.
  **Caught by:** the backoff test finding no recovery row. The fake now also takes answers per posting id. Removing
  the review-queue filter from the candidate query turns the exhaustion test red (checked by mutation from `clean`).
- **Compensating reversal in account-service (PR 5):** **Wrong:** the new invariant messages in `Posting` repeated the
  literal `"Posting "` five times. **Caught by:** PMD (`AvoidDuplicateLiterals`); one constant now. **Checked rather
  than assumed:** a second reversal under another id is refused by the database itself (`posting_reversed_once_uk`),
  not only by the service. Eight concurrent reversals with different ids reverse exactly once, and `LedgerIntegrityIT`
  checks the constraints with plain SQL, bypassing the application.
- **audit-service (PR 6):** **Wrong:** the dead-letter producer got `delivery.timeout.ms=10000` without lowering
  `request.timeout.ms` (Kafka's default is 30 s). Kafka refuses to create such a producer, so every dead-letter
  publication would have failed in production. **Caught by:** `AuditTrailIT`; its test producer comes from the same
  factory and could not be created. **Wrong:** assumed that Spring Kafka's error handler logs a failed attempt before
  retrying it. It retries silently, so a database outage would have stalled the consumer without a single log line.
  **Caught by:** `databaseFailure_isRetriedUntilTheEventIsRecorded`, which waited for a log line that never came; a
  retry listener now logs every attempt (identifiers and error type only). **Wrong:** the first envelope reader
  dropped parse exceptions to keep quoted message text out of logs. **Caught by:** PMD (`PreserveStackTrace`); the
  cause is now kept as a redacted copy with its type and stack trace but not its message. **Quality gates that pushed
  back:** Checkstyle (`MagicNumber`, `ReturnCount`), SpotBugs (`CT_CONSTRUCTOR_THROW` on the exception and the
  verification service, a parameter Spring Kafka marks as nullable).
- **Checked rather than assumed:** the hash test vector was computed by a separate Python implementation of the
  layout, with non-ASCII text so a length in characters instead of bytes would not match. Removing `FOR UPDATE` from
  the chain head lock turns the concurrency test red (duplicate sequence number); removing the "invalid events are not
  retried" rule turns the dead-letter test red (checked by mutation). The PII marker in the test messages appears
  nowhere in the full build log. The generalised PostgreSQL init script was run in a throwaway compose project (all
  three databases created), and the console producer's header syntax in the ADR-0010 procedure was tried against
  Kafka 4.3.1, which also showed that `--property` is deprecated there.
- **notification-service (PR 7):** **Wrong:** the use case's private helper was first named `notify(...)`, an
  overload of `Object.notify()` that reads like a monitor call. **Caught by:** reading the code before the first
  compile; renamed `sendAll`. **Wrong:** the per-channel loop created the outgoing message inside a `for` loop.
  **Caught by:** PMD (`AvoidInstantiatingObjectsInLoops`); a `forEach` over the policy's channels now. **Wrong:** the
  first failure text cast the outcome to `Outcome.Failed` unchecked. **Caught by:** review while fixing
  that line's length; it now uses a pattern match, and `failureText_isOnlyForFailedTransfers` pins the refusal.
  **Checked rather than assumed:** the test messages are built from the generated contract classes, as the
  transfer-service relay builds them, so the reader is tested against the real contract shape. Making
  `markProcessed` always report a new event turns `redeliveredEvent_notifiesOnce` red (the second delivery hits the
  `notification_once_uk` constraint and is retried forever; checked by mutation from `clean`). The IBANs, the
  beneficiary name and the synthetic addresses appear nowhere in the module's build log.
- **End-to-end tests (PR 8):** **Wrong:** the first audit tampering test replaced the deposit amount in an
  `AccountOpened` message, which carries no amount; nothing changed and the chain stayed `VALID`. **Caught by:** the
  test itself (expected `BROKEN`). It now changes the account id and first asserts that the text really differs.
  **Wrong:** logback's default DEBUG level made the Docker client copy every service's whole output into the build
  log. **Caught by:** reading the first run's log; the tests log at INFO now. **Checked rather than assumed:** the
  restarted transfer-service logs `attempted=1 settled=1` from its recovery job, and delaying that job by an hour
  turns `RecoveryAfterRestartE2EIT` red (checked by mutation). The names and IBANs sent by the tests appear nowhere in
  the build log or in any service's log.

## Week 4: identity, authorisation, data protection

- **Keycloak realm (PR 1, ADR-0012):** **Wrong:** the first plan gave `USER_ADMIN` Keycloak's `manage-users` role.
  **Caught by:** the owner asked whether a user administrator could grant `TRANSFER_APPROVE`; tried against a
  throwaway Keycloak 26.8.2, `manage-users` maps any non-administrative role, and built-in admin roles skip
  fine-grained permissions. A first fine-grained attempt (manage all users, map only `TRANSFER_CREATE`) still let the
  user administrator reset a checker's password. **Fixed:** customers get `TRANSFER_CREATE` from a `customers` group,
  and `USER_ADMIN` only manages that group's members; every allowed and refused action was tried with a real
  `USER_ADMIN` login and is listed in ADR-0012. **Wrong:** the first USER_ADMIN probe used the `corebank-cli` token
  and got 401 everywhere, which looked like success. **Caught by:** the 401 on the allowed actions too; the admin API
  only accepts admin console / `admin-cli` tokens, so the probe was repeated with `admin-cli`. **Checked rather than
  assumed:** the arm64 image (manifest list), placeholders in the import (`${...}` resolved from the environment),
  that tokens carry no name or e-mail, that the service account cannot use the password grant, and that login and
  admin events (with the representation) are stored. Giving a customer `TRANSFER_APPROVE` and putting a literal
  password in the file turns three `RealmExportE2EIT` tests red (checked by mutation).
- **JWT in account-service and audit-service (PR 2, ADR-0012):** **Wrong:** the renamed header filter was called
  `RequestContextFilter`. **Caught by:** every `@WebMvcTest` failed to start; Spring Boot already registers a bean
  with that name. **Fixed:** `LoggingContextFilter`. **Wrong:** a test still expected the correlation-id filter to
  replace a header containing a newline. **Caught by:** the test; Spring Security's firewall now rejects such a header
  before any filter of ours runs, which is the stronger behaviour, so the test uses a value the firewall lets through
  but the filter's pattern does not. **Wrong:** audit-service's test expected 405 for `POST /audit/verify`.
  **Caught by:** the test got 403; the deny-by-default rule answers before Spring MVC, as intended. The handler's 4xx
  branch is now tested directly; a first attempt through `Accept: application/xml` produced a 500, because the problem
  body cannot be written as XML. **Wrong:** the e2e check that a refused verification leaks no result looked for a
  missing `status` field, which every problem detail has. **Caught by:** review before the first run; it now checks
  `verifiedRecords`. **Checked rather than assumed:** tests sign tokens with their own key but decode them with the
  production issuer and audience validators; wrong audience, wrong issuer, expired, foreign key and `system:` subject
  each answer 401, and the e2e run gets real tokens from the repository's realm and finds the token's subject as the
  actor in the audit trail.
- **JWT and source account ownership in transfer-service (PR 3, ADR-0012):** No wrong turn reached a test run; two
  breakages were found by reading before the first run (Docker was paused). Existing ITs read transfers and the API
  document without a token; reads now go through the maker's or a checker's token, and the integration context opens
  the API document explicitly while `TransferSecurityTest` keeps it closed by default. With a `JwtDecoder` in the
  context, Spring Boot would also have required tokens on the in-process gRPC server that fakes account-service; the
  fake opens itself with its own interceptor, and securing the real gRPC API stays with ADR-0013.
  **Checked rather than assumed:** every IT write also sends `X-Actor-User-Id: spoofed-actor`, and the recorded maker
  and checker are still the tokens' subjects; disabling the ownership check turns
  `transferFromAnotherCustomersAccount_is403AndLeavesNoTrace` red (checked by mutation); a refused transfer leaves no
  row, no limit reservation, no outbox event and no posting request; the e2e run logs in as `customer1` and
  `checker1` through the repository's realm and finds their ids as the actors in the audit trail, and `customer1`
  cannot debit `customer2`'s account.
- **TLS and service account token on the internal gRPC API (PR 4, ADR-0013):** **Wrong:** the plan used Spring gRPC's
  `ClientCredentialsTokenSupplier`. **Caught by:** reading its source before writing the token test the owner asked
  for: it requests a new token on every call. **Fixed:** a supplier on Spring Security's authorized client manager
  that caches the token until 60 s before expiry, with 1 s connect and read timeouts that Spring Security's default
  token client lacks. **Wrong:** a `GrpcChannelBuilderCustomizer` meant to add the token interceptor to the
  `account-service` channel was never applied. **Caught by:** `AccountServiceClientIT` counted zero token requests.
  **Fixed:** the stub's channel is built with the interceptor explicitly. **Wrong:** our `GrpcExceptionTranslator`
  shadowed Spring's security exception handler, so a missing token answered `INTERNAL`. **Caught by:** the first
  `GrpcSecurityIT` run. **Fixed:** the translator maps the security exceptions itself; Keycloak's keys being
  unreachable is `UNAVAILABLE`, not `UNAUTHENTICATED`. **Wrong:** the test `spring.factories` that installs the
  in-memory certificates landed in `src/test/java/resources`. **Caught by:** every TLS call failing with
  `UNAVAILABLE`; moved to `src/test/resources`. **Wrong:** a loop guard `getCause() != root`, which
  `Throwable.getCause()` already guarantees. **Caught by:** PMD in the e2e build. **Wrong:** the e2e run copied the server key
  into the account-service container with mode `0440` from a host file, which keeps the host owner, so the service
  user (group root) could not read it. **Caught by:** account-service failing to start in every e2e test. **Fixed:**
  the files are copied as root:root. **Wrong:** the token supplier got its own `Clock.systemUTC()`.
  **Caught by:** `ArchitectureTest.ONLY_CONFIGURATION_CREATES_THE_SYSTEM_CLOCK` in the full verify. **Fixed:** it uses
  the application clock, which is the system clock in production. **Checked rather than assumed:**
  the generated keys are ignored (`git add infra/tls/generated/server.key` is refused) and gitleaks' `private-key`
  rule rejects a throwaway key staged outside that directory (shown, then deleted); with Keycloak unreachable a
  transfer stays `APPROVED` with 202 and recovery keeps its attempt limit and backoff; requiring any
  valid token instead of `LEDGER_POSTING` turns `tokenWithoutLedgerPosting_isPermissionDenied` red, and a refresh
  window longer than the token's life turns both cache tests red (checked by mutation).
- **Field encryption in account-service (PR 5, ADR-0014):** **Wrong:** the cipher used Tink's
  `AeadConfigurationV0` and `PrfConfigurationV0`. **Caught by:** the compiler; they are package-private in 1.24.0.
  **Fixed:** the public `AeadConfig2026` and `PrfConfig2026`. **Wrong:** `FieldProtectionException` extended
  `IllegalStateException`. **Caught by:** `PersonalDataAtRestIT`, which expected it and got Spring's
  `InvalidDataAccessApiUsageException`: the JPA exception translation of the `@Repository` converts every
  `IllegalStateException`. **Fixed:** it extends `RuntimeException`, so the cause stays visible. **Wrong:** the Java
  migration kept Flyway's connection in a local variable and numbered JDBC parameters with literals. **Caught by:**
  PMD (`CloseResource`) and Checkstyle (`MagicNumber`); the connection is Flyway's to close, and the positions are named
  constants. SpotBugs reported the returned `KeysetHandle`s as exposed internals; they are immutable, so the exclusion
  says so instead of copying them. **Checked rather than assumed:** Tink 1.24.0 is the newest release (Apache-2.0); its
  protobuf resolves to the 4.36.2 that gRPC manages, and the optional HTTP client is not pulled in. Without the table
  rewrite in `V10`, `EncryptExistingPersonalDataIT` finds the old names and TCKNs in the table files, and associated data
  without the row id lets a ciphertext copied to another row decrypt; both mutations turn tests red. Test keys are
  generated per run, so gitleaks has nothing to find.
- **Field encryption in transfer-service, Redis TLS and ACL users (PR 6, ADR-0014, ADR-0006):** **Wrong:** the test
  for a connection without a user expected Redis to accept the connection and refuse the first command. **Caught by:**
  the first `RedisAccessControlIT` run: Lettuce sends `HELLO` (and, over RESP2, another command) while connecting, so
  the connection itself fails with `NOAUTH`. **Fixed:** the test asserts that refusal. **Checked rather than
  assumed:** the Redis ACL was tried by hand before the tests were written (a connection without a user, the `default`
  user, the plaintext port, another key prefix, `FLUSHALL`, `KEYS`, `CONFIG`, a Lua script reading another key: all
  refused; the ACL file holds only password hashes). The compose service was started in a separate project: healthy,
  no password in its log, redis-cli checks the host name, and with an existing CA `certs-init` adds the Redis
  certificate and keeps the CA. Mutations turn tests red: no table rewrite in `V8`
  (`EncryptExistingPersonalDataIT`), a fixed associated data instead of the Redis key (`RedisIdempotencyStoreIT`),
  `~*` for transfer-service's user and an enabled `default` user (`RedisAccessControlIT`, three tests), and a store
  key that is not hashed (`IdempotencyWebTest`). No new dependency: Tink is the version account-service already uses,
  Lettuce comes with Spring Data Redis.
  **Wrong:** the end-to-end environment started Redis with a lambda (`withCreateContainerCmdModifier`) of
  `CorebankEnvironment`, whose single instance was built in the class's own static initialiser while the containers
  start on parallel threads. A lambda of a class that is still being initialised blocks its caller on the class
  initialisation lock, so the Redis thread waited for the static initialiser and the static initialiser waited for the
  Redis thread. **Caught by:** the owner, after the local run had hung for 1 h 27 min with no error: there was no time
  limit anywhere. A thread dump of the test JVM showed `main` in `CorebankEnvironment.<clinit>` and a ForkJoin worker
  "waiting on the Class initialization monitor"; the log stopped at "Creating container for image: redis", and the
  Redis container was never created. **Fixed:** the instance is built in a holder class, after `CorebankEnvironment`
  is fully initialised; failsafe kills a hung end-to-end run after 15 minutes (`forkedProcessTimeoutInSeconds`) and the
  CI job stops after 20 (`timeout-minutes`), where GitHub's default is 6 hours. Local end-to-end runs by the assistant
  now have a 20-minute limit; when it is hit, the thread dump and `docker ps` are saved before the run is stopped.
- **Audit payload encryption (PR 7, ADR-0014):** **Checked rather than assumed:** the v2 test vector comes from a
  separate Python implementation of the layout, the same script that first reproduced the existing v1 vector byte for
  byte, so both vectors rest on one independent implementation. Hashing the ciphertext as UTF-8 text instead of bytes
  turns the v2 vector red (checked by mutation; the test ciphertext is deliberately not valid UTF-8). The check
  constraint was tried with the triggers switched off, the way `AuditChainTamperIT` tampers. The end-to-end tests
  used to find a request's audit records by searching the stored message for account and transfer ids; with an
  encrypted message that is impossible, so they now find them by the correlation id each request is sent with; a
  transfer finished by the recovery job is found through the correlation id of the request that created it. **Wrong:**
  the old lookup was replaced in one end-to-end class only. **Caught by:** the compiler, in the first `-Pe2e` run; the
  two other classes that used it were changed the same way. No new dependency: Tink 1.24.0, as in the other two
  services.
- **API gateway (PR 8, ADR-0015):** **Wrong:** the Redis ACL test expected every refusal to start with `NOPERM`.
  **Caught by:** the first `GatewayRedisAccessControlIT` run: a command the user may not run, called inside a Lua
  script, is reported as `ERR ACL failure in script` (a key outside the user's prefix inside a script is still
  `NOPERM`). **Fixed:** that case asserts the script failure and names the command. **Wrong:** a constant `1` in the
  limit's validation, and two classes holding shared injected beans; **caught by** PMD and SpotBugs, fixed with a named
  constant and an exclusion in the style of the existing ones. **Checked rather than assumed:** Spring Cloud Gateway
  5.0.5 comes from the Spring Cloud BOM already in the build (Apache-2.0); no other new library. Its `RedisRateLimiter`
  logs a Redis failure as ERROR and answers 429 without problem details, so the gateway has its own filter that reuses
  the gateway's token bucket script and therefore needs only the script's commands in the ACL. The owner asked for a
  test showing that the limit runs after the token check: `GatewayIT.rateLimit_appliesOnlyAfterTokenValidation`.
  Checked by mutation: a temporary limiter placed before the security chain, keyed by the unverified `sub` of the
  bearer token, turns it red (`expected 401 but was 429` after the third forged token).
  **Wrong:** the rate limit tests expected exactly the (burst + 1)th request to get 429. **Caught by:** CI, not the
  local run: on the runner the fourth request got 200 although the four took 0.17 s. Spring Cloud Gateway's script
  reads `redis.call('TIME')[1]`, whole seconds, so requests that straddle a second boundary get a refill. **Fixed:**
  the tests send until the first 429 and allow one boundary refill (two in the end-to-end test); ADR-0015 says the
  bucket refills in whole seconds.
- **Reversal contracts and domain (PR 9, ADR-0016):** **Wrong:** a test approved a reversal and expected a single
  event, forgetting the request event still pending in the aggregate. **Caught by:** the first run of
  `TransferReversalTest`; the test now drains the request event first, as the other decision tests do. **Checked
  rather than assumed:** the generated DTOs keep one inheritance chain (`TransferReversedPayloadV1` extends
  `TransferReversalDetailsV1` extends `TransferDetailsV1`), so the existing transfer fields stay in one place; the
  catalog test's topic pattern now allows hyphenated event names, and every existing topic still matches. The owner
  asked for a test that a REVERSED transfer cannot get a new reversal request:
  `TransferReversalTest.request_ofAReversedTransfer_isRefused`; letting `request` accept a REVERSED transfer turns it
  red (checked by mutation). No new dependency.
- **Reversal API, posting and recovery (PR 10, ADR-0016):** **Wrong:** the first gateway test for reversal writes only
  checked that the request got through, which it would also do under the standard limit. **Caught by:** reading it
  against a gateway route that leaves reversals out (checked by mutation: still green). **Fixed:**
  `GatewayIT.reversalWrites_countAgainstTheTransferWriteLimitOnly` asserts that the transfer-write bucket exists in
  Redis and the standard one does not; the same mutation now turns it red. **Wrong:** the recovery job got a second
  round (reversals after transfers) and `SchedulingConfig` now demands a lock longer than both rounds, but the default
  lock and the end-to-end environment's 15 s lock were left at their old values. **Caught by:** `SchedulingConfigTest`
  for the defaults, and by reading `CorebankEnvironment` for the end-to-end one, which would have stopped the
  transfer-service container at startup. **Fixed:** default 10 minutes, end-to-end 25 s. **Wrong:** a string `"404"`
  repeated in the controller and a database violation rethrown as a domain exception without its cause. **Caught
  by:** PMD; fixed with a named constant and a constructor that keeps the cause. **Wrong:** the V7 migration test
  expected the latest migration to be V8. **Caught by:** the first full `verify` after V9 was added; it now checks that
  V6, V7 and V8 were applied in that order, so a later migration does not break it again. **Checked rather than
  assumed:** each owner addition is held by a test that a mutation turns red: 202 instead of 201 for the request,
  REJECTED counted as active (in the domain and in the partial unique index:
  `ReversalFlowIT.newRequestAfterARejectedOne_isAccepted`), and the RECOVERY_EXHAUSTED flag removed
  (`RecoverUnknownReversalsServiceTest`). **Tooling:** the editor's Java language server wrote into `target/` while a
  `clean` build ran, which gave missing-class errors that had nothing to do with the change; nothing is edited while a
  full build runs. No new dependency.
- **End-to-end tests through the gateway (PR 11, ADR-0015, ADR-0016):** **Wrong:** the approved plan, and the
  owner's addition built on it, expected reverser1 deciding their own reversal to get 422
  `REQUESTER_CANNOT_DECIDE_REVERSAL`. **Caught by:** reading the realm and `SecurityConfig` before writing the test:
  decisions need `TRANSFER_APPROVE`, which reverser1 does not hold, and no synthetic person holds both roles, so the
  role check answers 403 first. The assistant stopped and asked; the owner chose to assert 403 and keep the realm
  clean (the 422 rule stays covered by the domain and service tests). **Wrong:** the first design ran the
  small-limit gateway against the same Redis. **Caught by:** reading the limiter and the Redis ACL before running
  anything: the key prefix is fixed and `SELECT` is not allowed, so the two gateways would have shared every user's
  bucket. **Fixed:** the second gateway has a Redis of its own, and the development certificate names both Redis
  hosts (`REDIS_NAMES`), since the clients check the host name. **Checked rather than assumed:** the scenario gateway
  runs the application's default limits; the whole suite passed through it with no 429, and no retry on 429 was
  added (owner's rule: a 429 there is a finding). Answering 403 instead of 404 when a customer reads an existing
  reversal turns `ReversalE2EIT.customerReadingAReversalOfTheirTransfer_getsTheSameNotFoundAsForNoReversal` red
  (checked by mutation). **Not asserted:** that the scenarios really pass the gateway. The default client is
  pinned to it by construction, but a successful response carries no mark of the gateway, and its Redis keys
  expire within seconds. No new dependency.

## Week 5: notes carried over from week 4

Points from the week 4 ADR review, for the week 5 plan; none is implemented yet.

- **Reversal notification:** when notification-service tells the holders about a reversal, the message carries no
  reason code and no staff id, the same tipping-off rule as reading a reversal (ADR-0016, MASAK's disclosure ban).
- **Long-pending reversal requests:** a pending request does not expire (ADR-0016); a metric of the oldest pending
  request and an alarm once it waits too long.
- **Certificate expiry:** an alarm before the development PKI's server certificates (gRPC, Redis) expire
  (ADR-0013).
- **Panel login:** the Angular panel gets its own Keycloak client using the authorization code flow with PKCE,
  public, no client secret (ADR-0012).
- **Audit viewer access:** a written rule for who may read audit records in the panel (`AUDIT_READ` only), and what
  it shows of an encrypted record (ADR-0011, ADR-0014).
- **Metrics and alarms:** events in a dead-letter topic (ADR-0010), entries on the transfer and reversal review
  queues (`POSTING_ID_CONFLICT`, `POSTING_ALREADY_REVERSED`, `RECOVERY_EXHAUSTED`), and failing or skipped
  scheduled jobs (ADR-0008).

## Week 5: CI, observability, admin panel

- **Given:** the private project guide (week 5 scope), the week 5 notes above, the PR plan approved by the owner and
  the owner's decisions on the CI fix, the panel, metrics, tracing and alarms.
- **CI without Maven Central rate limits (PR 1, ADR-0017):** **Checked rather than assumed:** the 429s were read from
  the logs of the failed runs instead of being blamed on load: two came from PMD looking up a site descriptor that
  does not exist, in the build job, because the dependencies job skipped PMD; one came from the dependencies job
  itself on a changed pom. The new resolution command was tried from an empty local repository in a separate
  worktree, then the build was run offline: the first version filtered tests with `-Dtest=...`, and the offline test
  run failed on `surefire-junit-platform` (Surefire stops before resolving its provider when no class matches).
  **Fixed:** a JUnit tag no test carries, which lets Surefire and Failsafe resolve the provider and run nothing; then
  `-o verify` (all tests) and the offline end-to-end run passed. **Tooling:** the first local attempt ran `clean` in
  the working tree while the editor's Java language server was running; it rewrote `contracts-grpc/target/classes`
  one second after the jar was packaged, so account-service failed to compile against a jar without
  `AccountStatus`. Experiments that need `clean` now run in a separate worktree the editor does not watch.
- **Reversal notifications (PR 2, ADR-0016):** **Wrong:** three Javadoc edits made by script joined a new sentence
  to the end of an existing line instead of wrapping it. **Caught by:** Checkstyle (`LineLength`). **Wrong:** none
  in the logic reached a test run; the existing `notifiedTopics_areThePostedAndFailedTopics` failed as it should and
  was renamed for the third topic. **Checked rather than assumed:** the tipping-off rule is held by the type, not by
  care in the templates: the reversed outcome has no field for the reason code or the staff ids. The test reads a
  `FRAUD_SUSPECTED` reversal built from the generated contract classes and checks every message rendered from it;
  a mutation that reads a reversal as a failure with the reason as its code (a plausible copy of the failure branch)
  turns two tests red. No new dependency.
- **Metrics, Prometheus and Grafana (PR 3, ADR-0018):** **Wrong:** the first management endpoint test in
  account-service expected 404 for an Actuator path that is not exposed; the API's security chain answers first, with
  401. **Caught by:** the test itself; the assertion now accepts 401, 403 or 404 without a body, and a comment says
  why. **Wrong:** the gateway's health answered 503 in the full build: Spring Boot added a Redis health check, which
  runs `INFO`, and the gateway's ACL user may not (`NOPERM`, seen in the log of a run with the check switched back
  on, which turned the health test red again). A DOWN status for Redis would also contradict the gateway's fail-open
  limiter (ADR-0015). **Caught by:** `ManagementEndpointsIT` in the gateway. **Fixed:** the Redis health check is off
  in the gateway and in transfer-service, which keeps serving reads without Redis (ADR-0006). **Wrong:** the images
  set the bind address as `MANAGEMENT_SERVER_ADDRESS`, which Spring's relaxed binding also reads as
  `management.server.address`; notification-service, whose only port is the management port, refused to start with
  it. **Caught by:** the end-to-end run (its container exited; the services' own tests never set the variable).
  **Fixed:** the variable is `MANAGEMENT_BIND_ADDRESS`, which nothing binds by itself. A new end-to-end test
  (`MetricsE2EIT`) sends a transfer through every service, then reads every management port: health without details,
  metrics with the service's tag and none of the names, TCKNs or IBANs sent, and no route for them through the
  gateway. A local run of the five services showed every dashboard query returning data; it also showed Prometheus's
  own scrapes counted as HTTP traffic, so the HTTP panels leave out `/actuator` paths. **Checked rather than
  assumed:** removing `ManagementSecurityConfig` turns three account-service tests red (the deny-by-default API chain
  refuses the scrape); a container reaches a port bound to the host's 127.0.0.1 through `host.docker.internal` on
  Docker Desktop (tried with a throwaway HTTP server), not on Linux, so `.env.example` says to bind the Docker bridge
  there; the Prometheus rule fires after two minutes and resolves, by `promtool test rules`; Grafana provisions the
  data source and the dashboard and refuses anonymous requests (401), tried in a throwaway compose project.
  **Tooling:** the editor's Java language server again wrote a class it could not compile (the new Actuator import)
  into `target/classes`, and Maven's incremental build kept it ("Unresolved compilation problem" at startup); full
  builds now run in a copy of the tree the editor does not watch. **Dependencies:** `spring-boot-starter-actuator` and
  `micrometer-registry-prometheus` (Apache-2.0, versions from Spring Boot's BOM); the images `prom/prometheus:v3.16.0`
  (Apache-2.0) and `grafana/grafana:13.2.7` (AGPL-3.0, run unmodified, see ADR-0018).
- **Job metrics and alarms (PR 4, ADR-0018):** **Wrong:** a gateway test kept the counter value in a `double` and the
  first job metrics caught `RuntimeException` to record a failure. **Caught by:** Checkstyle (`IllegalType`,
  `IllegalCatch`); the run is now recorded in a `finally` block, which also covers errors. **Wrong:** SpotBugs flagged
  the shared meter registry kept by `ScheduledJobMetrics` (excluded like the other injected collaborators) and the
  backlog gauge's method reference in a non-final constructor (the class is final now). **Design corrected before
  any code relied on it:** the plan said to alarm when the failure count rises; for the outbox relay, which runs every
  500 ms, every Kafka hiccup would have fired it, and a short window would have missed the daily expiry's failure.
  The alarm now fires while a job's newest failure is newer than its newest success, over all instances. **Checked
  rather than assumed:** the relay handles Kafka errors itself, so its runs always looked successful; a run in which
  Kafka left an event unacknowledged now counts as failed (`OutboxRelayIT` with Kafka paused), and the backlog age
  promised in ADR-0007 is a gauge with its own alarm. Three mutations of the rules (no `for`, per-instance instead
  of per-service, `min` instead of `max`) each turned `promtool test rules` red. A run ShedLock skipped is no run in
  the metrics (`ApprovalExpiryJobIT`). No new dependency (Micrometer came with PR 3).
  **Owner's review:** the failing alarm waits a minute (`for: 1m`), and the staleness alarm must not go quiet after a
  restart. **Wrong:** the first version counted a service's start as the job's last success, so restarting a broken
  daily job reset its 26-hour clock; nothing had checked restarts. **Fixed:** the clock comes from Prometheus's
  7-day history (newest success, or the earliest start if none), with rule tests for a broken job restarted, a job
  that never succeeds across restarts, and a healthy restart. Mutations: a 1-minute lookback (history lost) and
  latest instead of earliest start each fail two restart tests. **Wrong:** the new test for alternating failures and
  successes passed with `for: 0m` as well; its evaluation times all fell on samples where the success was newer.
  **Caught by:** the mutation run; the test now also evaluates where the failure is newer.
- **Compose ports on the loopback interface (owner's request, separate small PR):** PostgreSQL, Redis, Kafka and
  Keycloak were published on every interface. **Checked rather than assumed:** from this machine's LAN address the
  running Kafka (9092) and PostgreSQL (5432) answered; with the new mapping, in a throwaway compose project on other
  ports, neither answered on the LAN address, PostgreSQL answered on 127.0.0.1, and a Kafka admin client on the host
  created a topic through the advertised `localhost` listener, which therefore needs no change. The services started
  with `spring-boot:run` still listen on every interface (API ports 8080-8083, gRPC 9090); they are out of this
  change.
- **Dead letters, review queues and pending reversals (PR 5, ADR-0018):** **Design checked before coding:** a
  dead-letter counter per topic, created with its first dead letter, would start at one, and Prometheus's `increase`
  cannot see a step in a series' first sample; so there is one counter per consumer, registered at zero on startup,
  and the topic stays in the ERROR line. The alarm uses `increase`, so a restart (counter back to zero) neither ends
  it nor raises it. Rule tests: a dead letter, a restart during the alert, a restart alone, a dead letter after a
  restart and one before the first scrape. Mutations caught: `delta` or the raw counter instead of `increase` (the
  restart test), a 1-hour window, `offset 1h` instead of the day's minimum for the queues, `>=` instead of `>` for the
  reversal limit, per-instance instead of per-service queues. The review queues and the oldest pending reversal are
  read from the database at every scrape (new partial index V10). No new dependency.
- **Certificate expiry (PR 6, ADR-0018):** **Checked rather than assumed:** Spring Boot 4.1's `SslMeterBinder`
  (read from the jar) reports key store and trust store chains of every SSL bundle, so the services needed no code;
  Redis's certificate is in no bundle, so a blackbox exporter probes it (verified against a throwaway compose project:
  TLS 1.3 handshake with CA verification, 89 days left, nothing in Redis's log; Prometheus recorded the expiry).
  **Wrong:** the first rules file defined the recording rule twice (promtool lint: duplicate rule), the expected
  `humanizeDuration` text was "1w 6d" where Prometheus writes "13d", and the probe test ran with a 1-day evaluation
  interval, so a `for: 2m` could never pass. **Caught by:** `promtool check rules` and `test rules`. Mutations caught:
  no `time()` for the probe, 13 instead of 14 days, 1 instead of 3 days, no `for`, no exporter-down branch.
  **Dependency:** `prom/blackbox-exporter:v0.30.0` (Apache-2.0), compose and CI only. **Wrong:** a rewrite of the
  dashboard JSON with one-space indentation turned a 68-line change into 1600; caught in the diff stat and redone.
- **Traces and JSON logs (PR 7, ADR-0019):** **Checked rather than assumed:** `TracingIT` checks that the outbox rows
  carry the caller's trace id with a new span id; `OutboxRelayIT` checks that the relay sends the stored value as the
  `traceparent` header, and the consumers' dead-letter tests that the JSON ERROR line carries the trace id of the
  record's header; together they cover the path from request to consumer. Spring Boot's JSON writer was run against
  Turkish letters, a quote and a backslash: it escapes only the last two, so the substring checks for personal data in
  logs stay valid. The end-to-end wait for "Started ... Application" still matches the JSON line. Jaeger 2.23.0 was
  started on its own and accepted an OTLP/HTTP span that its query API then listed. Spring Kafka's producer observation
  was left off in the relay: on, it would replace the stored `traceparent` with the relay's own trace. **Wrong:**
  several new lines exceeded 120 characters (caught by Checkstyle); the trace context was collected in a `HashMap`
  (caught by PMD, now a carrier that keeps only `traceparent`); and an older migration test asserted that V10 was the
  latest version, so the new V11 failed it (caught by the integration tests; it now asserts only that later migrations
  follow the Java one). The JSON format writes every key of the logging context, so the actor's user id, there only for
  events, appeared in log lines; two idempotency tests that forbid the maker's id in the log caught it, and the field is
  now excluded. **Wrong:** the assumption that the tests trace like production because Spring Boot's test support
  switches off only the export. Spring Boot 4.1 configures propagation only while export is on (read from its conditions
  after `TracingIT` found the outbox column empty: a span existed, but the propagator had no fields), so no test service
  read or wrote a `traceparent`, and the end-to-end setting `MANAGEMENT_TRACING_EXPORT_ENABLED=false` would have done
  the same. **Caught by:** `TracingIT`. Tests and e2e now switch off only the OTLP exporter. **Dependencies:**
  `micrometer-tracing-bridge-otel` 1.7.3, `opentelemetry-exporter-otlp` and `opentelemetry-exporter-sender-jdk` 1.62.0
  (all Apache-2.0, versions from Spring Boot's BOM; the OkHttp sender excluded), `jaegertracing/jaeger:2.23.0`
  (Apache-2.0, compose only).
- **Management panel client (PR 8, ADR-0020):** **Checked rather than assumed:** the realm change was imported into a
  throwaway Keycloak 26.8.2 and driven through the real login form by a script before any test was written: the four
  staff logins got tokens with their own role only and the gateway's audiences, the password grant, a code without its
  verifier, a foreign redirect URI and a reused refresh token were refused, and the command-line client still worked.
  npm showed that keycloak-angular 22.0.0 declares Angular 22, so K4 needs no fallback. **Wrong:** the staff-only
  condition was configured with `negateOutput` instead of Keycloak's `negate`; Keycloak imported it without a complaint
  and let customer1 and useradmin1 in. **Caught by:** the throwaway login run; the key was read from the admin API's
  description of the authenticator, and `PanelLoginE2EIT` now logs a customer in through the form. A first re-check
  after the fix still let them in because the container was restarted rather than recreated, and the import skips an
  existing realm. **Dependencies:** none in this PR; keycloak-angular (MIT) and keycloak-js (Apache-2.0) come with the
  panel skeleton.
- **Transfer list and reversal queue (PR 9, ADR-0016):** **Checked rather than assumed:** the queries' optional
  filters (`:status is null or ...`) were run against PostgreSQL in `ListingIT`, not only against the in-memory fakes,
  because a null parameter of an enum type is where JPQL and the driver disagree most often; the gateway test checks
  that the query string reaches transfer-service unchanged, since the panel's paging depends on it. The tests share one
  database, so `ListingIT` gives each first-page test a day of its own instead of asserting totals. **Wrong:** the first
  version of the reverser's test asserted that every listed reversal was REJECTED without creating one; run on its own
  the list was empty and AssertJ's `containsOnly` fails on an empty list, so the test now rejects a reversal first and
  checks that the pending one is absent. **Caught by:** running `ListingIT` alone. The first version also left pending
  reversals behind, against the convention of `ManualWorkMetricsIT`, whose oldest-pending gauge reads the whole table;
  noticed when reading that test, and `ListingIT` now rejects what it leaves pending. **Wrong:** three test and fake
  lines exceeded 120 characters. **Caught by:** Checkstyle in the full `verify`, two runs before it passed. The
  end-to-end suite was not run locally for this PR; it was left to CI at the owner's request.
- **Account list (PR 10, ADR-0012):** `GET /api/v1/accounts` follows the existing visibility rule of `Requester`:
  account administrators every account, a customer their own, other staff an empty page with a total of zero, so the
  answer reveals nothing. Two narrow listing methods (`listAll`, `listOwnedBy`) replace a nullable filter, so the
  queries are Spring Data's derived queries with no null parameter. Customer balances come from the row; only the few
  funding accounts read their ledger-derived balance, one query each. Migration V12 adds the list indexes and drops
  the single-column customer index, which the new `(customer_id, opened_at, id)` index covers. **Checked rather than
  assumed:** `AccountApiIT` checks the order, the customer's pages and a funding account's balance against PostgreSQL;
  the funding account is found on the last one-item page (the seeded rows are the oldest) rather than on a first page
  that other tests' accounts could fill. **Wrong:** the first version of that test compared the funding balance with a
  helper that sums whole postings, which is always zero for a balanced ledger; caught when reading the helper before
  the first run, and the test now compares with the single-account balance endpoint. **Dependencies:** none.
- **Audit records API (PR 11, ADR-0021):** **Checked rather than assumed:**
  - The masking was tested with a real Tink cipher and a transfer message shaped like the contract.
  - An IBAN inside an array is masked too, which a field-name rule alone would have missed.
  - The JSON walk only copies and masks strings: amounts, nulls and booleans come back unchanged.
  - The end-to-end test compares the whole answer with every name, TCKN and IBAN the run created, not only the
    fields the test knows.
  - `AuditRecordsIT` runs the query's `CAST(:x AS TEXT) IS NULL` filters against PostgreSQL, where an untyped null
    parameter would fail.

  **Wrong:**
  - Two methods had four `return` statements, over Checkstyle's limit; one now uses a `switch` over the JSON node
    type, the other a helper.
  - A test read the response body with a call that throws a checked exception.

  - The end-to-end test collected `eventType` with `findValuesAsString`, which also finds the copy inside each
    message, so every type appeared twice. It now reads only the record-level field.

  **Caught by:** Checkstyle and the compiler for the first two, before any test ran; the local end-to-end run for
  the third. **Dependencies:** none.
- **Panel skeleton (PR 12, ADR-0022):** **Checked rather than assumed:**
  - keycloak-angular's source, not only its README: its initializer only logs a failed `keycloak.init`, so the panel
    would start with nobody signed in. The route guard therefore sends an unauthenticated visitor to a page that
    offers to sign in again, and a test covers that case.
  - The built `index.html` before writing the security policy: Angular's subresource integrity adds an inline import
    map and critical-CSS inlining an inline event handler, both of which `script-src 'self'` would block. Both are off.
  - A real login in a browser against a throwaway Keycloak with the realm file: the PKCE redirect, the token
    exchange under the policy (no console error), the nonce-styled shell, nothing in local or session storage, and
    sign-out ending the Keycloak session.
  - The compose service with a read-only file system and no capabilities, reaching the host's gateway port.
  - A unit test compares the panel's staff roles with the realm's scope mapping for `corebank-panel`.

  **Wrong:**
  - The smoke test looked for `ngCspNonce` with its capital letters; the built page has `ngcspnonce`, so a correct
    image failed. The match is now case-insensitive.
  - The first refusal checks ran `docker run` in the foreground: had the settings check ever let a bad value through,
    the test would have hung on a running nginx instead of failing. They now run `nginx -t`, which exits either way,
    and also check the refusal's message.
  - A test helper took a union of two component types, which `TestBed.createComponent` does not accept.

  **Caught by:** the smoke test's own first run for the first, reading the test for the second, the compiler for the
  third. **Dependencies:** Angular 22.3 (MIT), keycloak-angular 22.0.0 (MIT), keycloak-js 26.2.5 (Apache-2.0),
  RxJS (Apache-2.0), tslib (0BSD); development only TypeScript 6 (Apache-2.0), Vitest 5 and jsdom (MIT),
  Prettier 3 (MIT); image `nginxinc/nginx-unprivileged:1.30.6-alpine` (Apache-2.0). Angular CLI 22.3 needs Node
  24.15 or later; the local Node was 24.14, so the CLI ran in the `node:24.23.0-alpine` container.
- **Panel accounts and transfers (PR 13):** **Checked rather than assumed:**
  - The pages in a browser against a throwaway Keycloak and a stand-in gateway that recorded each request. Every
    list call reached it through nginx with a bearer token and without a cookie, with the page and status from the
    address bar. A checker sent to the accounts page got the no-access page and sent no request.
  - Amounts are never turned into numbers: the shown value is the service's decimal string grouped by thousands,
    tested up to twenty digits.
  - A status in the address that the service does not know is dropped rather than sent, so it cannot become a 400.

  **Wrong:**
  - The first tables ran off the edge of a narrow window; seen in the browser check, they now scroll sideways.
  - The smoke test (PR 12) found the main script with `main-[A-Z0-9]*.js`, but Angular's file hashes may contain
    lower-case letters and `-` (`chunk-D-hcnF-R.js` in this build); it passed only because this build's main hash
    happened to fit. Seen in the build output; the pattern now takes every hash character.

  **Dependencies:** none.
- **Approval queue and reversal requests (PR 14, ADR-0022):** **Checked rather than assumed:**
  - Read every write endpoint's answers before writing the panel. An approval answered 200 can be `FAILED`, and 202
    means the outcome is unknown, so the panel reads the status, not the HTTP code.
  - In a browser, against a stand-in gateway that answered the first approval with 502, the retry sent the same
    Idempotency-Key and got the posted result.
  - A reversal request sent only `{"reasonCode": ...}`.
  - A reverser saw the reversal queue without any decision button.

  **Wrong:**
  - The panel called the 502 "refused", which would make a checker think nothing happened when the outcome was
    unknown. It now says the outcome is unknown and that a retry is safe.
  - Two tests reused one transfer id for two rows, which Angular reports as duplicate tracking keys.
  - A test compared a button's text without trimming it.

  **Caught by:** the browser check for the first, the test run for the other two. **Dependencies:** none.
- **Audit viewer (PR 15, ADR-0021, ADR-0022):** **Checked rather than assumed:**
  - Read audit-service's response records before writing the page's types (`messageReadable`, `hashFormat`,
    `firstBrokenSequenceNumber`, `breakReason`).
  - In a browser, against a stand-in gateway: every call carried the bearer token and no cookie, a correlation id the
    service would refuse was never sent, and a message containing `<img src=x onerror=...>` was shown as text.
  - The chain is verified only on request, because it reads every record.

  **Wrong:**
  - The page was first given the path `/audit`, which is the gateway's prefix: nginx would have forwarded the page
    itself to the gateway. It is now `/audit-trail`.
  - The dev server's proxy keys were `/api` and `/audit`, which match by prefix and would also have caught
    `/audit-trail`. They are now `/api/` and `/audit/`, and a test reads `proxy.conf.json`. The smoke test checks that
    nginx serves `/audit-trail` as the panel.
  - The filter form's button and each record's message button were both labelled "Show", which a test found
    ambiguous; the filter's is now "Filter".

  **Caught by:** a review of the path against the proxy rules for the first two, the test run for the third.
  **Dependencies:** none.
- **Trace, metrics and browser test (PR 16, ADR-0019, ADR-0022, K9):** **Checked rather than assumed:**
  - gRPC trace propagation, which week 5 PR 7 left to this PR. One transfer, started with the test's own
    `traceparent`, is one trace in Jaeger. It has spans of all five services, including
    `LedgerService/PostTransfer` as a client span in transfer-service and a server span in account-service.
  - Every application metric an alarm rule reads is exported by a running service. An alarm on a missing metric would
    never fire and never say so.
  - The browser test approves a real transfer, which the API then shows `POSTED` with the checker on it.
  - The e2e job took about 3 minutes in CI before this PR; with the panel build and the Playwright image it stays far
    below the 20-minute limit, so Playwright stays in the job (K9).

  **Wrong:**
  - The panel's Dockerfile used `COPY --chmod`, which only BuildKit understands. Testcontainers builds with the
    legacy builder, so the panel image did not build. The script is executable in git, so a plain `COPY` keeps the
    mode; the smoke test's refusal checks would catch a lost bit.
  - Playwright wrote its results into the tests' root-owned directory as the unprivileged `pwuser`. They now go to a
    temporary directory.
  - The browser first opened the panel as `http://panel:8080`, which is not a secure context, so keycloak-js had no
    Web Crypto for PKCE. The Chromium flag that should have marked the origin as secure had no effect. The browser now
    shares the panel container's network, so the panel is `localhost`, as for a real user.

  **Caught by:** the end-to-end runs, each failing with a clear cause; the third only after the test was made to print
  where the browser stopped and the console's errors. **Dependencies:** `@playwright/test` 1.65.2 (Apache-2.0) and
  the image `mcr.microsoft.com/playwright:v1.65.2-noble`, test only; Jaeger 2.23.0 as in compose.
- **Week 5 progress (2026-12-08):** PRs 1-15 merged (#33-#36, #38-#48, plus #37 for the compose port bindings), main
  green after each; PR 9 (#42) was left to CI at the owner's request while they were away and merged on their
  return. PR 16 (trace, metrics and browser test; wrap-up) closes the week.

## Week 6: notes

- **Nightly reconciliation first:** the nightly job that compares every account's balance with its ledger and the
  audited endpoint `/ops/reconciliation-runs` (project guide) are week 6's first task, with a metric of the last run
  and an alarm on any imbalance.

## Week 6: reconciliation, operations and the close of P1

- **Given:** the private project guide (week 6 scope and the definition of done), the week 6 plan approved by the
  owner with its decisions (K1-K20; dead-letter retention 14 days, log collection left as a known limit, SonarCloud
  keys), and the notes above.
- **Nightly reconciliation (PR 1, ADR-0023):** **Checked rather than assumed:**
  - account-service had no ShedLock and no lock table; both arrive with the job (V13), as in transfer-service.
  - The checks that repeat the database's own triggers (per currency, per posting) are tested by writing a posting
    with the triggers switched off for one transaction (`session_replication_role = replica`), as a superuser could,
    and repairing it afterwards. The test class gets a database of its own, because other classes assert that the
    whole ledger adds up to zero.
  - Runs during 200 concurrent transfers never report a difference.

  **Wrong:**
  - The gauge's value function was declared `double`, which Checkstyle bans everywhere (money rule); it returns an
    `int` now. The first version of the metrics class also had only a constructor and static methods, which
    Checkstyle reports as a utility class.
  - The SQL repeated the signed-amount `CASE` through `String.formatted` text blocks; SpotBugs flagged the format
    strings (`\n` instead of `%n`). The view `ledger_signed_line` replaces both the formatting and the repetition.
  - The test expected the adapter's `IllegalStateException`; `@Repository` translates it into Spring's
    `InvalidDataAccessApiUsageException`. The test now checks the root cause and the message.
  - The test opened accounts without an actor in the logging context, which account opening requires (ADR-0012).

  **Caught by:** Checkstyle and SpotBugs in `./mvnw verify`, and the first run of `ReconciliationIT`.
  **Dependencies:** ShedLock 7.11.0 (Apache-2.0), already used by transfer-service.
- **Main after PR 1: a rate limit and a flaky trace test (fix PR before PR 2).**
  - **429:** the first main run after PR 1 failed in the dependencies job ("Resolve dependencies"), not in the build
    or end-to-end job, which run offline (ADR-0017). PR 1 changed account-service's pom (ShedLock), so the cache had
    to be rebuilt; PMD's lookup of `spring-boot-starter-parent:xml:site:4.1.3` got 429 until the retries ran out
    (3.5 minutes). A rerun of the failed jobs passed that job. This is the second 429 in the dependencies job, both
    after a pom change; ADR-0017 keeps a mirror as the next step if it keeps happening there.
  - **`TraceE2EIT` failed on the rerun**, after passing on the PR and locally. The test waited until every service
    appeared in the trace and then checked the gRPC spans once. Each service exports its spans in batches and a span
    only when it ends, so Jaeger already had transfer-service's security filter spans while its gRPC client span
    (which ends later) was still in the next batch; the check ran in between and found only the filter spans.
  - **Fix:** the wait now covers the whole condition: every service and both ends of the gRPC call
    (`LedgerService/PostTransfer` in transfer-service and in account-service) must be in the trace before anything
    else is checked; the personal data checks run on that complete trace. The upper bound stays 60 seconds; nothing
    was made longer.

  **Wrong:** the test (written with AI help in week 5) treated "every service has sent a span" as "the trace is
  complete". **Caught by:** CI on main, once, after passing on the PR.
- **Reconciliation runs endpoint (PR 2, ADR-0023):** `GET /ops/reconciliation-runs` and `/{runId}` for
  `AUDIT_READ`, routed by the gateway; every other `/ops` path stays unrouted. **Checked rather than assumed:**
  - Both browser and CLI tokens already carry account-service as an audience, so `AUDIT_READ` works there without a
    realm change.
  - The job's schedule and its minimum lock time are both configurable, so the end-to-end test can run it every ten
    seconds; with the one-minute minimum the lock alone would have spaced the runs a minute apart.

  **Wrong:**
  - The slice test checked that the list leaves out each run's differences with `extractingPath(...).isNull()`,
    which fails on a path that does not exist at all; it uses `doesNotHavePath` now.

  **Caught by:** the first run of `ReconciliationRunControllerTest`.
- **Configuration names in the documentation (PR 3):** ADR-0021 named AUDIT_PAYLOAD_KEYS, a variable that never
  existed (the key is `AUDIT_PII_KEYS`); the ADR review found it. `scripts/check-documented-env-names.sh` (CI job
  "Documentation checks") now checks every tracked Markdown file: a name in backticks in UPPER_SNAKE_CASE must appear
  outside the documentation, one with a configuration suffix must be defined in `.env.example`, compose, an
  `application.yml`, CI, the end-to-end environment or `infra/`, and every command that appends to `.env` must first
  check that the key has no value. The README's key commands now have that form (`^NAME=.`, because the lines copied
  from `.env.example` exist with empty values), and every password hint says `openssl rand -hex 24`.
  **Checked rather than assumed:**
  - Run against the old ADR line, the script names `docs/adr/0021-...md:77`; an unguarded `echo ... >> .env` and a
    suffixed name found only in Java code are reported too (tried with temporary edits, then reverted).
  - Two names the first run reported are right: `MANAGEMENT_TRACING_EXPORT_ENABLED` and
    `MANAGEMENT_TRACING_EXPORT_OTLP_ENABLED` are Spring Boot 4.1's own variables (read from its configuration
    metadata; the older `management.otlp.tracing.export.enabled` is deprecated with an error). They, Spring's
    `SPRING_PROFILES_ACTIVE` and a SpotBugs pattern are listed with their reason in
    `scripts/documented-external-names.txt` instead of being hidden by a looser pattern.
  - This entry first wrote the wrong name in backticks, and the script reported it; the script's own comment, which
    names it too, had counted as a definition. The script and its list are no longer searched.
  - The script runs on macOS's bash 3.2 as well (no `mapfile`, no associative arrays). Run from outside a repository
    it first reported success, because `cd "$(git rev-parse ...)"` goes on when git fails; the root is now assigned
    first, which stops the script.
  - ShellCheck 0.12.0 now checks every tracked shell script in the same job. It found a real race in the panel's
    smoke test (SC2337): `printf ... | grep -q ...` under `pipefail` can fail although the text is there, because
    `grep -q` exits at the first match and the writer gets SIGPIPE; a negative check (`... | grep -q ... && fail`)
    could pass for the same reason. The checks read here-strings now.

  **Dependencies:** ShellCheck 0.12.0 (GPL-3.0), run only as the `koalaman/shellcheck` image in CI; nothing is linked
  or shipped.
- **No personal data in URLs, user ids out of logs (PR 4, ADR-0019):** an ArchUnit rule in account-service,
  transfer-service and audit-service (`PersonalDataInUrlRules`, one copy per service, since services share no code):
  path variables are UUIDs; query parameters are numbers, booleans, enums, UUIDs or `correlationId` / `eventType` as
  text; nothing in a path or query is named like personal data. `PersonalDataInUrlRulesTest` shows the rule refuses
  five ways in on purpose-built controllers. The panel's `url-parameters.spec.ts` keeps its requests to the same
  parameters. ADR-0019 has a Tests section and explains which services may log a user id (none; audit-service's
  `reader=` is the deliberate exception, ADR-0021). **Checked rather than assumed:**
  - The gateway, audit-service and notification-service never use the logging context, so they need no
    `actorUserId` exclusion (K18, option a); an ArchUnit rule now refuses `org.slf4j.MDC` there.
  - account-service and transfer-service excluded the field in `application.yml`, but no test showed that the
    exclusion works: `ReconciliationIT` and `TracingIT` now write lines while the logging context holds a user, and
    neither the field nor the id appears. With the exclusion removed (tried in a copy), `TracingIT` fails on
    `"actorUserId":"maker-1"` in the line.
  - ArchUnit sees no parameter names; the rule takes the name from `@PathVariable` / `@RequestParam` or, as Spring
    does, from the compiled parameter (the build compiles with `-parameters`).
  - ADR-0019 still said the only query parameters were page numbers and sizes; statuses, the correlation id and the
    event type had come since.

  **Wrong:** the rule's first version had four returns in one method (Checkstyle `ReturnCount`); a test fixture added
  a UUID to an int. The panel test first used a real-looking IBAN and a common name; they are synthetic now (bank
  code 99999, "Sentetik"). Local Node 24.14 is below Angular's minimum, so the panel tests ran in the CI's Node image.
  **Caught by:** Checkstyle and the compiler in `./mvnw verify`, and review before the commit.
- **Gateway alarms (PR 5, ADR-0018, K20):** `CorebankGateway5xxRateHigh` (warning 5 minutes, critical 15),
  `CorebankGatewayLatencyHigh` (p95 above one second for 10 minutes), and the security alarms
  `CorebankGatewayAuthFailureSurge` (401 and 403 above 30 a minute and three times the hour before) and
  `CorebankGatewayAuthFailuresHigh` (above 30 a minute for 30 minutes); Grafana panel "Gateway 401/403 per minute".
  **Checked rather than assumed:**
  - Requests the WebFlux security filter refuses never reach a route; `GatewayRequestMetricsIT` shows they are still
    counted in `http.server.requests` with status 401 and 403, and that the timer keeps histogram buckets for p95.
  - promtool's first run disagreed with three expectations, and the rules were right each time: the "above 5%" tests
    put a busy and a quiet instance in one test, which the rule adds up per service (split into two tests); the
    surge's value is per minute, not per second; and a refusal rate that is high from the start is a surge against
    "the hour before" until that hour has caught up, which is what the second alarm is for. The `for` periods start
    a few minutes in, once the rate has samples; the evaluation times allow for it.
  - A restart, whose counters start again at zero, raises neither a surge nor errors (rule test).
- **SonarCloud (PR 6, ADR-0001 and ADR-0017 amended):** CI job "SonarCloud analysis" after the build and panel jobs,
  offline like them, with the JaCoCo reports and the panel's lcov report; a red "Sonar way" gate fails CI. The panel
  is analysed through a Maven module of its own (`frontend/panel/pom.xml`, packaging `pom`, only the analysis
  settings). The first analysis (automatic, before this PR) reported six issues and no security hotspot; each was
  read in the code, and all six were real enough to fix, so none is marked as a false positive:
  - **Vulnerability `java:S4502` (3):** the management chains of account-service, transfer-service and audit-service
    switched CSRF protection off. Nothing there could be exploited (no session, no cookie, every write denied), but
    switching it off bought nothing either, so it stays on now; the gateway's chain had the same line, which the rule
    did not report, and lost it too. `ManagementEndpointsIT` in each of the four shows that a scrape still opens no
    session, that a write is refused and, in the three servlet services, that the chain holds the CSRF filter. The
    write's status alone proved nothing there: with the line put back (tried in a copy) the write is refused all the
    same, and only the filter check fails.
  - **Bug `java:S6218` (3):** the key parsers' `NumberedKey` was a record with a `byte[]`, whose `equals`, `hashCode`
    and `toString` use the array's reference. Nothing compared or printed it, so no wrong result came of it, but the
    record also handed out the secret array itself. It is a small class now, in `libs/crypto` since the next entry,
    that keeps the material inside and offers only what the keysets need: the id, the key bytes for Tink, the
    comparison against the hash key, and wiping.
  - **Duplication (10.0%):** every duplicated block has its copy in another service, none within one. ADR-0001's
    amendments record what follows: the encryption code became a library (next entry), the other technical copies
    move into one when they change, domain copies stay, and nothing is excluded from the analysis to hide them.
  - **The PR's own analysis (gate red):** `githubactions:S6505`, `npm ci` without `--ignore-scripts` in the panel
    job, lets every dependency's install script run in CI. All three installs (CI, the panel's and the browser
    test's Dockerfiles) now skip them. The panel has five packages with one (esbuild, `@parcel/watcher` and the
    optional `fsevents`, `lmdb`, `msgpackr-extract`); without the scripts the tests, the coverage and the production
    build gave the same results on Debian and Alpine, and both images passed their checks, so no `npm rebuild` was
    needed. The gate's second condition, 18.3% duplication in new code, came from fixing `NumberedKey` in both of its
    copies; the owner chose to move the encryption code into a library first (next entry, ADR-0001).

  **Checked rather than assumed:** the issues, their rules and the duplication per file were read from SonarCloud's
  API, not guessed from the summary; the plugin's `help` goal resolves its libraries, so the analysis job can stay
  offline (ADR-0017).
  **Wrong:**
  - The first `NumberedKey` class kept the array its caller passed in (PMD `ArrayIsStoredDirectly`); it decodes the
    key itself now, so the array is never anyone else's.
  - The new test expected the servlet services to refuse the write with 403; they answer 401, and refuse it with CSRF
    switched off as well, which is why the test checks the chain instead.
  - The panel module's first pom put `npm test -- --coverage` in an XML comment, where `--` is not allowed; Maven
    refused to read the pom.
  - A first run of the panel tests in the CI's Node image, with the working copy mounted, deleted the local
    `node_modules`; `npm ci` restores them, and later runs copy the panel into the container.
  - Following ADR-0017's old rule, the pull request raised `MAVEN_CACHE_VERSION` to `v3`. No `v3` cache existed, so
    the dependencies job had to download everything, and Maven Central refused the wrapper's download of Maven
    itself in both runs (third 429 in that job, the first on Maven's own download). The bump was needless, because
    the poms changed too. With the owner's decision: back to `v2`, the rule now raises the version only when the
    command changes and no pom does, Maven has a cache of its own keyed by the wrapper's settings, and the wrapper
    step retries after 30, 60 and 120 seconds. A mirror stays ADR-0017's next step.
  **Caught by:** PMD and the first run of `ManagementEndpointsIT` in `./mvnw verify`, Maven's pom parser, the
  panel's local tooling, and the pull request's CI (the cache version).
  **Dependencies:** `@vitest/coverage-v8` 5.1.2 (MIT, same version as Vitest, panel dev dependency only);
  `sonar-maven-plugin` 5.9.0.7382 (LGPL-3.0; a build plugin that runs only in CI, nothing linked or shipped).
- **Crypto library (before PR 6, owner's decision; ADR-0001 amended, ADR-0014's tests updated):** SonarCloud's gate
  refused PR 6 for 18.3% duplication in new code. That came from fixing `NumberedKey` in each of its identical copies.
  A custom gate is a paid feature and rewriting the copies to look different would game the measure, so the owner
  chose a narrow library. `libs/crypto` now holds the encryption and key code of account-service, transfer-service
  and audit-service: `FieldCipher`, `KeyedHash` (account-service's `BlindIndex` and transfer-service's `KeyedHash`
  were the same class), key loading with `NumberedKey`, and the exceptions. The services keep their settings, their
  key port, their column enums (which implement the library's `EncryptedColumn`) and thin adapters. Domain code and
  the other technical copies stay where they are; a copy moves into a library the next time it changes.
  **Checked rather than assumed:**
  - Stored ciphertexts stay readable: the associated data keeps the format `table.column:row`, and a library test
    decrypts a value encrypted directly with that format.
  - ArchUnit in the library: it depends on the JDK and Tink only, so it cannot reach a service, domain code or Spring.
  - The services' integration tests (database, Redis, Kafka) ran unchanged against the library.
  - The library's tests are the services' former crypto tests, merged. The services kept the tests of their own
    settings (each problem names the service's variable) and dropped the parsing cases the library now covers.

  **Changed on purpose:** a refused key list now wipes the keys it had already decoded (before, only a list that was
  accepted was wiped). audit-service's message for an entry without a key now matches the others ("is not set"
  instead of "has no key"). A keyset that cannot build its primitive is named by its setting in the message.
  **Wrong:** the first version threw the duplicate-id error inside a `try` that caught it to wipe the keys (PMD
  `ExceptionAsFlowControl`); the keys are wiped in a `finally` now. SpotBugs reported the new pair of keysets as
  exposing mutable state; `KeysetHandle` is immutable, and the existing exclusion for the services' key sources now
  covers the library's pair too, with the same reason.
  **Caught by:** PMD and SpotBugs in `./mvnw verify`.
- **Dead null check in the outbox relay (after PR 6; ADR-0001's copies rule clarified):** SonarCloud's first CI
  analysis of main reported two bugs (`java:S2583`, reliability C): `OutboxRelay.relayRound()` in account-service
  and transfer-service checked `round == null` after `TransactionTemplate.execute`, which can never be true. The first,
  automatic analysis had no classpath and missed it. **Checked rather than assumed:** Spring 7.0.11's bytecode
  declares `<T extends @Nullable Object> T execute(...)`, so the result is nullable only when the callback's is, and
  `publishClaimedBatch()` never returns null. No test reached the branch. The owner clarified ADR-0001's rule: a change
  of behaviour moves a copied class into a library first; a mechanical change applied identically to every copy, such
  as deleting dead code, is made in the copies. The line went from both copies, which still differ only in their
  package names.
- **Services in compose (week 6, PR 7, ADR-0024):** the five services run in docker compose, built from source by a
  multi-stage root `Dockerfile` (one Maven run, BuildKit cache, one target per service); the end-to-end tests keep
  the service Dockerfiles, and `scripts/check-service-images.sh` keeps the runtime lines of both equal. Each service
  gets only its own secrets; health checks on the readiness group order the start. **Checked rather than assumed:**
  - The services already separate the issuer they check from where they fetch keys (`KEYCLOAK_JWK_SET_URI`,
    `KEYCLOAK_TOKEN_URI`), so no Java changed; a token fetched through compose's gateway named the host issuer.
  - The development certificates already name `account-service` and `redis`, so TLS works by service name.
  - Kafka already had an in-network listener (`kafka:29092`); the plan's `kafka:19092` would have been a second one.
  - The runtime image ships `curl`, so the health checks need no extra package.
  - The bind-mounted key is `0600` and owned by the host user, unreadable for the services' user on Linux;
    `certs-init` copies it into a volume only account-service mounts, root-owned and readable by group 0 (`0440`).
  - From a clean clone with a fresh `.env` and shifted ports (a separate compose project): one command started
    everything healthy, the panel approved a transfer through the gateway, Prometheus and Grafana showed the five
    services up, and one Jaeger trace covered all five.

  **Wrong:** the first version of the check script piped into `grep -q` under `pipefail` (ShellCheck SC2337, a race
  on the exit code). **Caught by:** ShellCheck in "Documentation checks", run locally before the commit.
- **Only the gateway reaches the services (week 6, PR 8, ADR-0015 amended):** compose has an internal `backend`
  network for the services and their back ends and an `edge` network for what people use; only the gateway, Keycloak,
  Prometheus and Jaeger are on both. `compose.debug.yml` publishes the service APIs for debugging, and CI's "Compose
  smoke test" job runs `scripts/compose-smoke.sh` from a generated `.env`. **Checked rather than assumed:**
  - Docker publishes no port of a container whose networks are all internal, so PostgreSQL, Redis and Kafka, which
    stay published as developer tools (K7), join a network of their own, and the debug file does the same for the
    services.
  - The smoke script fails when it should: with `compose.debug.yml` it stopped at "account-service:8080 is published".
    The edge check detects reachability (a container on `backend` gets an HTTP answer from account-service with the
    same `wget` call), and a service on `backend` cannot open a connection to the internet.
  - The CI build would have downloaded every dependency from Maven Central again inside Docker, against ADR-0017; the
    restored repository now enters the build as the named context `maven-seed` and Maven runs `--offline` there.

  **Wrong (found while checking, not fixed here):** after a service's container is recreated with a new address, the
  gateway keeps sending its requests to the old one and answers 500 until its DNS cache expires: Reactor Netty's
  resolver keeps Docker's answers for their TTL. Reproduced by recreating account-service on a new IP; restarting
  the gateway clears it. It has existed since PR 7 put the services in compose. **Caught by:** a manual negative test
  of the smoke script, which recreated the services under the gateway. Raised with the owner as a separate fix.
- **Recreated containers at new addresses (after PR 8, owner-approved fix before PR 9; ADR-0024 amendment):** the
  gateway kept a recreated service's old address for Docker's DNS TTL (ten minutes) and answered 500; the panel's
  nginx resolved the gateway once, at start-up, and answered 502 until it restarted. The gateway's route client now
  keeps an address at most 5 s (`corebank.gateway.service-addresses.cache-max-time-to-live`), and nginx resolves the
  gateway per request through Docker's DNS (`PANEL_DNS_RESOLVER`). **Checked rather than assumed:**
  - Both failures were reproduced before the fix: placeholder containers held the old addresses while the service
    came back. The panel image built from main answered 502 after the gateway moved; the fixed one answered 200.
  - transfer-service's gRPC channel needed no change: a transfer posted right after account-service moved, because
    grpc-java resolves the name again when the connection fails. JDBC, Kafka, Lettuce, the token request and the
    trace exporter use the JVM's resolver, whose cache keeps an answer 30 s.
  - The gateway's JWKS client still keeps Keycloak's address for the DNS TTL; the keys are cached, so this is noted as
    a known limit in ADR-0024 instead of changed.
  - The smoke script's recreation steps first used `mapfile`, which the bash 3.2 that macOS ships lacks; a read loop
    replaced it, so the script runs locally as well as in CI.

  **Wrong:** the placeholders take the old addresses with `docker run --ip`, which passed on Docker Desktop but which
  Docker Engine on Linux refuses on a network without a configured subnet. **Caught by:** CI's "Compose smoke test"
  on the pull request; `compose.ci.yml` now fixes the subnets of `backend` and `edge` for CI only, so local networks
  keep Docker's own ranges.

  **Caught by:** `scripts/compose-smoke.sh` now recreates the gateway and account-service at new addresses on every
  CI run and checks the panel, the gateway and a gRPC posting; `ServiceAddressConfigTest` and `GatewayIT` check the
  limit on the client Spring Cloud Gateway builds; the panel's smoke test refuses a resolver value with extra nginx
  parameters.

- **Run it and the demo (PR 9).** The README's Run it section now starts with a Docker-only path: copy `.env.example`,
  generate every empty secret with `grep -q ... || echo ... >> .env` lines, one `docker compose up`, the addresses to
  open, and how to stop and clean up. `docker compose --profile demo run --rm demo-data` runs `scripts/demo-data.sh`
  in a small container on the edge network, so the demo data goes through Keycloak and the gateway like any client;
  the Demo section walks through approval, reversal, the audit trail, Jaeger, Grafana and a reconciliation run.
  **Found while writing:** `.env.example` gave seven secrets (the database passwords, Keycloak's admin password, the
  demo users' password and transfer-service's client secret) the value `change-me`, which the guarded commands treat
  as a value, so a fresh clone would have run with them; the README listed no command for them either. They are now
  empty in `.env.example` and generated like the other keys. **Checked:** the README's commands, extracted from the
  file and run twice on a fresh copy, add each key once and give the four database passwords one value; the compose
  smoke test loads the demo data on every CI run, and the script fails unless each transfer ends in its expected
  status.

- **Kafka TLS and SCRAM users (PR 10, ADR-0025).** Both client listeners are SASL_SSL with SCRAM-SHA-512, the
  controller listens on Kafka's loopback only, and each service connects as its own user. **Checked rather than
  assumed:**
  - The `apache/kafka` image's start script formats the storage through its own wrapper, which cannot add a SCRAM
    user; without one no client can log in to create users. `infra/kafka/start-kafka.sh` writes the settings itself
    and adds `admin` with `kafka-storage.sh format --add-scram`.
  - Whether the services' integration tests would follow the new `SASL_SSL` setting to their plain Testcontainers
    broker: Spring Boot's Testcontainers connection details return `PLAINTEXT` (read from the class), and the full
    `./mvnw verify` (361 integration tests) passed unchanged apart from a dummy password property.
  - Before wiring compose, a throwaway broker showed the cases `KafkaSecurityE2EIT` now pins: a service user with its
    password lists the topics, a wrong password fails with `SaslAuthenticationException`, TLS without SASL and
    plaintext time out, and the controller port cannot be reached from another container.
  - Kafka's key goes to Kafka through a volume `certs-init` fills (owner uid 1000, mode 0400), not the bind-mounted
    `infra/tls/generated`: on Linux the host user owns that key with mode 600, which Kafka's user could not read.

- **Kafka ACLs and 14-day dead letters (PR 11).** KRaft's `StandardAuthorizer` with no default allow; `acls.sh`
  grants each service its own topics (by prefix), its consumed topics, its group prefix and its own dead-letter topic;
  dead-letter retention is fixed at 14 days (owner's K10 decision, KVKK storage limitation). **Checked rather than
  assumed:**
  - The super users include `ANONYMOUS`, which looks like a hole: the broker registers with its controller over the
    plaintext controller listener without a name, so without it the broker cannot start under the authorizer. That
    listener is bound to the container's loopback and every client listener authenticates, so no client can be
    `ANONYMOUS`; `KafkaSecurityE2EIT` already pins that the controller port is unreachable.
  - On a throwaway broker, before the tests: transfer-service writes `posted`, notification-service and
    account-service cannot; notification-service reads `posted` only under its group prefix and not `requested`;
    audit-service cannot read or write notification-service's dead-letter topic. `KafkaAccessControlE2EIT` pins these.
  - The allowed producer check writes only to audit-service's own dead-letter topic: a test message on an event topic
    would reach both consumers as an invalid event and land in their dead-letter topics, an alarm in a real run.
  - The dead-letter retention setting is gone rather than given a new default: an existing `.env` copied the old
    30-day value from `.env.example`, and the `.env` commands never overwrite a key, so a default alone would not have
    applied the decision. (The documentation check then caught this entry naming the removed variable.)

- **Limit per client address before the token check (PR 12).** A WebFilter in front of Spring Security counts every
  request per client address with the existing token bucket script. `X-Forwarded-For` is believed only from trusted
  proxies (compose: the panel's nginx, by host name), read right to left. **Checked rather than assumed:**
  - `InetAddress.getByName` resolves anything it does not take for a literal, so a header value such as `999.1.1.1`
    or a host name would have made the gateway query DNS for a name the client chose. Header values are matched
    against strict literal patterns first; `ClientAddressResolverTest` asserts that no lookup happens.
  - Spring Security's `IpAddressMatcher` would have been the obvious range matcher, but it implements a servlet
    interface and the gateway's `ArchitectureTest` forbids servlet types; a small `AddressRange` does the CIDR check.
  - The panel's nginx used `$proxy_add_x_forwarded_for`, which appends to what the browser sent; it now replaces the
    header with `$remote_addr`, so the gateway's right-to-left walk is not even needed for the panel.
  - The panel has no fixed address in compose (a fixed subnet would force existing stacks to recreate their network),
    so it is trusted by host name, looked up again every 5 seconds off the event loop; an unresolved name trusts
    nothing, so a missing panel fails safe.
  - IPv6 clients are bucketed per /64: one host may use any address in it.
  - The first test of the bucket's expiry called `TTL` as the gateway's Redis user and was refused by the ACL, which
    is right; the test now checks only that the key is under the gateway's prefix.

- **Upgrading a running stack (owner's bug report after PR 11).** The owner's `git pull` and
  `docker compose up -d --wait` left Kafka running without an authorizer: its start script had changed, but a
  bind-mounted file is invisible to compose, so the container was not recreated, and the new `kafka-init` stopped
  with exit code 1 and no reason. **What AI missed and how it was caught:**
  - Every check AI ran started from nothing (clean clone, CI's fresh stack), so a stale container could never show
    up; the owner found it. AI's local instructions for PR 11 also said `up -d --wait` without `--build`.
  - `acls.sh` sent `kafka-acls.sh`'s output to `/dev/null`; the tool prints its errors on standard output, so the
    reason disappeared with it. Reproduced on a throwaway broker before the fix; now the error line is printed, with
    the command that recreates a broker without an authorizer.
  - The owner suggested a content hash as a label. compose's own `configs` were tried first and are bind mounts
    outside Swarm (the file changed, the container kept running). Small images with the scripts inside and
    `pull_policy: build` do it natively: tried on a throwaway project (unchanged: kept; changed: recreated), then in
    the clean clone with a changed `start-kafka.sh` and a plain `up -d --wait` (only Kafka and `kafka-init` recreated).
  - The new upgrade test (`compose-upgrade-smoke.sh`, CI job "Compose upgrade test") runs the earlier revision in the
    same working tree: a second checkout would change every bind mount's path, and compose would recreate those
    containers, hiding exactly this fault. Run from PR 10 to PR 11 it failed as the owner's stack did.
  - Its first run from main to the fix found a second, older fault: a recreated Redis was called at its old address
    for ten minutes, because Lettuce 7 resolves with Netty's DNS resolver, not the JVM's as ADR-0024 had claimed
    without checking. transfer-service answered 503 to every transfer write meanwhile. Both Redis clients now cap
    the DNS cache at 5 s, and the smoke test recreates Redis at a new address.
  - AI's ADR text said the upgrade "passes from main to this change" after a local run only (Compose 5.8.1); CI's job
    failed with the same 503. The owner's hypothesis, that the test returned to a wrong commit after the earlier
    revision, was checked first: the script now logs both commits and returns by the saved SHA, and both were right.
    The image ids it now logs showed the cause: CI's Compose 2.38.2 rebuilt the gateway, transfer-service,
    account-service and audit-service but left their containers on the old images (no `com.docker.compose.image`
    label on containers created by `up --build`). The update command is now `up -d --build --force-recreate --wait`
    (README), and the smoke test fails, naming the container, when one runs an earlier image than its tag.
  - The same CI run failed `ClientAddressRateLimitIT` (PR 12) once: 401 where 429 was expected. AI's test assumed the
    request after the burst is always refused, but the bucket script reads Redis's clock in whole seconds, so requests
    that cross a second boundary get one more through. `GatewayIT` already allowed for that one refill; the new test
    did not. It now allows one refill as well.

- **The outbox becomes `libs/outbox` (before open-banking-service).** AI proposed the library because a third copy of
  the relay would have broken SonarCloud's 3% duplication gate on new code; the owner approved it and asked that the
  relay's behaviour tests move with it and the library depend on no domain or service (ArchUnit). **What AI got
  wrong and how it was caught:**
  - The script that cut the moved tests out of the services' `OutboxRelayIT` searched for helper names as plain
    text, matched them inside other tests and deleted two tests that had to stay (the undecryptable-row test and a
    helper). Caught by listing the remaining test methods before building; redone with a brace-counting cut by exact
    signature, checked the same way.
  - The library first lacked `slf4j-api` (the services had it through their starters); the compiler caught it.
  - AI gave each service two small adapter classes for the library's ports (the encrypting codec and the job
    monitoring), the same in account- and transfer-service: new copies in the pull request that removed the old ones.
    SonarCloud's gate caught them (3.6% duplicated new lines, limit 3%). The library now has factories, and each
    service builds the two from its field cipher and job metrics in a few lines of its own configuration.


- **open-banking-service: consents and `ConsentGranted` (ADR-0026).** The owner chose the customer id as the partition
  key, the states `RECEIVED`, `AUTHORISED`, `REJECTED`, `REVOKED` and `EXPIRED` with a configured authorisation
  window, identifiers only, and asked that a new database be created on an existing volume without a new password.
  **What AI got wrong and how it was caught:**
  - The schema first marked the scopes and accounts `uniqueItems`, for which the code generator emits a Jackson 2
    annotation the project does not have; the compiler caught it. The domain refuses duplicates instead.
  - The scope enum was first given its own `javaType` name; the generator wrote it only on a clean build, so a second
    `install` failed to compile. Caught by building twice; the enum is now nested in the payload class.
  - The publishing IT read the topic at the default `localhost:9092` instead of the test container's address, so the
    event never arrived; caught by the IT's 30-second timeout and the consumer's log lines.
  - Checkstyle (seven constructor parameters), PMD (an assignment inside an expression), SpotBugs (a class exposing
    its list) and ArchUnit (a rule on a layer that does not exist yet) each caught a first version.

- **The access token handling becomes `libs/security` (before the consent API).** AI found that the consent API would
  need a fourth copy of the token rules, the 401/403 handler, the management chain and the service account token
  (about 500 duplicated lines, past SonarCloud's 3% gate) and asked the owner, who chose a library first. **What AI
  got wrong and how it was caught:**
  - The script that switched the three services' token converters to `RealmRoles` removed the imports it knew about
    but left two that only audit-service's converter had; Checkstyle caught them.
  - The script that added an import to three transfer-service ITs inserted it before every matching import line (15
    times in one file); caught by counting the lines before building.
  - The library's handler test first used a plain `JsonMapper`, which writes a problem's properties under
    `properties` instead of at the top level as Spring Boot's mapper does; the test caught it and now registers the
    same mixin.

- **The consent API, `ConsentClosed` and the expiry job (ADR-0026, ADR-0013).** The owner approved the file plan with
  the third party naming the customer and the accounts, ownership checked over gRPC at authorisation, and added two
  requirements: account-service checks the gRPC role per method, so open-banking-service's `ACCOUNT_LOOKUP` reaches
  the lookups only, and every closing of a consent is published and audited (KVKK: when and by whom consent ended).
  AI chose one `ConsentClosed` with a reason over one event per transition and wrote down why. **What AI got wrong and
  how it was caught:**
  - ADR-0026 had promised that a revocation never overtakes its grant; with closings on a topic of their own that is
    not true. Caught while designing the closing event; the ADR now says consumers order a consent's events by time.
  - The web slice test shared its in-memory fakes across tests through the cached Spring context, so one test's
    "account-service down" made the next test's revocation fail with 409 and a listing see another test's consent.
    The two failing tests caught it; the fakes are reset before each test.
  - The management IT expected 404 for unexposed actuator paths; with the API on its own port they fall to the API's
    security chain and answer 401, as in transfer-service. Caught by the IT and aligned with transfer-service's.
  - SpotBugs caught the request and response records exposing their lists and the correlation id filter writing a
    request header back, PMD a `null` assignment and a needless qualified name, Checkstyle five long lines (one in a
    gateway test, found only by the full build).
  - The test properties first left the gRPC channel's CA bundle at the development CA's path, which does not exist in
    CI; no test reaches account-service over TLS (the end-to-end tests do, with real certificates), so the tests'
    bundle now trusts nothing extra.

- **kafka-init in parallel (ADR-0025).** After #71 main's end-to-end job failed once: kafka-init passed its two-minute
  limit. AI measured instead of raising the limit: on CI it had taken 77 to 115 s for weeks (49 tool calls, one JVM
  each), so each new topic ate the margin. The owner asked for speed as the fix, a limit only as a safety margin, and
  the timings on record. Measured in an isolated harness (own network and image tag, the owner's stack untouched),
  four CPUs: **55.0 s before, 18.0 s after** on a fresh broker, 11.3 s when everything exists; 2 CPUs: 58.5 s before,
  31.0 s after; **on CI 40.8 s, after 77 to 115 s**. The ACLs and topics were compared one by one before and after: identical. The limit stays at two
  minutes. **What AI got wrong and how it was caught:**
  - The new helper was missing from the image: its `.dockerignore` admits only listed files. The harness's image build
    caught it.
  - The first test of the failure paths ran under zsh, which does not split an unquoted expansion, so every case
    reported a missing password; rerun under bash, the cases showed the real behaviour.
  - kafka-acls.sh adds every combination of its users, operations and resources, so not every user's grants fit one
    call as first planned: a dead-letter write and a group read differ in operation and pattern type. Grants are
    merged only where all three match, which the ACL comparison confirmed.
  - AI read ShellCheck's SC1091 notes on the new `source` lines as harmless information; CI fails on any finding, so
    the pull request's documentation job went red. The directive named the helper relative to the script, not by the
    path ShellCheck is given; with `source=infra/kafka/kafka-calls.sh` CI's exact command passes. AI's watcher of the
    checks also never ended, because `gh pr checks` exits non-zero when a check fails and the loop took that for
    "not done yet"; the owner noticed an older watcher of the same kind left running for 17 hours.

- **Account information under a consent (ADR-0026, ADR-0013).** The owner approved AI's four proposals (a separate
  gRPC service on account-service reachable with `ACCOUNT_LOOKUP` only; the IBAN in the account list alone; a closed
  account refused with 409 and left out while the consent lives on; an access log line and a counter instead of audit
  events) and added: no TCKN or holder name in any answer, no IBAN or amount in logs, metrics or traces, the reason for
  keeping reads out of the audit chain and the next step written in ADR-0026, and an end-to-end test that closes one
  account after the grant. **What AI got wrong and how it was caught:**
  - The controller was first marked `@Validated`, so a bad `page` or `size` became a `ConstraintViolationException`
    from the proxy and answered 500 instead of 400. The web slice test caught it; like the other services'
    controllers it now relies on Spring MVC's own method validation.
  - The unit test of account-service's balance read expected the opening posting's amount, but the in-memory store
    keeps a customer's balance on the account; the test caught it and opens the account with that balance.
  - The exception handler's log line still said "Consent request refused" for refused reads; found in review and made
    neutral.
  - Checkstyle caught a long javadoc line; a Maven run restricted to one IT with `-Dit.test` failed the modules
    without a match until `-Dfailsafe.failIfNoSpecifiedTests=false` was added.

- **Two flaky end-to-end failures, looked at together.** The owner asked for both to be recorded side by side.
  - **`TraceE2EIT`, second time.** The first time (#51, above) the test checked the gRPC spans once, before Jaeger had
    the batch that held them; the wait now covers the whole trace. On 2026-12-10 it failed again during PR 15's local
    run, for a different reason: one query to Jaeger's API took longer than its 10-second timeout. The method that
    reads the trace turned every `IOException` into an `IllegalStateException`, which the 60-second wait does not ask
    again, so one slow answer ended the test after 30 s. CI was green and a rerun passed. **Fix:** a timed-out query
    is now an `AssertionError`, which the wait asks again, at most three times in a row; a third timeout in a row and
    any other failure still end the test at once. The 60-second upper bound is unchanged. What the two have in
    common: a test that waits for an eventual state must treat a "not yet" answer as "ask again", and only that.
  - **42 Keycloak logins in one local run (2026-12-10, before #72).** Every failure was a login of the test JVM
    (`RealmTokens`) to Keycloak's port mapped on the host: the first waited 25 s and got EOF, the rest got
    connection reset or refused. The owner asked whether the services start asking for tokens before Keycloak is
    ready. They do not: Keycloak's container counts as started only when `/health/ready` answers, the services
    start after it (and after kafka-init), and they contact Keycloak only for their first token or first signing
    key, not at startup. No container died or ran out of memory, the Kafka tests (no logins) passed, and the rerun
    passed. The likely cause is the host side of Docker's port forwarding while the owner's own compose stack (15
    containers, about half of Docker's memory) ran next to the tests; it has not happened on CI. It cannot be
    proved: the run kept no Keycloak log. **Change:** `saveLogs` now keeps Keycloak's and Jaeger's logs with the
    services', so the next such run shows their side.

- **PR 16a: transfer-service's payment initiation API and its trust boundary (ADR-0026).** The owner approved the
  payment initiation plan with four controls on the trust boundary: transfer-service checks the debtor account itself,
  the relaying service is recorded apart from the maker and visible in the audit trail, `PAYMENT_INITIATION` opens
  the two gRPC methods only and no HTTP endpoint, and the ADR explains the compromised-service case and why token
  exchange was not chosen. AI proposed the optional event field `initiatingClientId` (ADR-0001) and the column
  `initiating_client` for the second control. **What AI got wrong and how it was caught:**
  - The new migration was named `V10__...` after a look at only the last three file names; `V10` to `V12` existed.
    Flyway refused to start ("more than one migration with version 10") in the first integration test run; it is
    V13. A stale copy in `target/classes` made the next run fail the same way until a `clean`.
  - The fake account-service shares the test's gRPC server, and the new security rules refuse every service but the
    payment API. AI first excluded the fake with Spring gRPC's `ServerInterceptorFilter`, which compiled but did
    nothing: Spring Boot 4.1 does not hand that filter to the server factory, and the test transport does not use
    the factory customizers. The integration tests showed every lookup answering UNAUTHENTICATED. The fake now
    serves its calls in its own first interceptor, so transfer-service's rules never see them.
  - On the gRPC path no HTTP filter fills the logging context, so the relayed payment's events would have carried the
    actor `system:unattributed` and a random correlation id. Found while writing the ADR, before any test asked for
    it: the use case now runs as the customer (`ActorContext.runFor`), a gRPC interceptor takes `x-correlation-id`,
    and `PaymentInitiationGrpcIT` checks both in the outbox.
  - The first draft of the ADR called Keycloak's token exchange a preview feature; the realm runs Keycloak 26.8,
    where standard token exchange is supported. Corrected before commit, with the real reasons kept.
  - ArchUnit refused the gRPC api package, whose rule assumed transfer-service only calls gRPC; it is now two rules,
    one per contract package. SpotBugs flagged a possible null authentication, PMD the type parameter names, and
    Checkstyle two long lines in the e2e module, which the main build does not check.
  - A customer test token without `azp` was refused as UNAUTHENTICATED where the test expected PERMISSION_DENIED; real
    Keycloak tokens always carry `azp`, so the test token got one.

- **PR 16b: payment initiation in open-banking-service (ADR-0026).** Payments under a consent with the
  `PAYMENT_INITIATION` scope, the customer's authorisation, the call to transfer-service's API from 16a, recovery of
  unknown outcomes by the expiry job, `PaymentInitiated` and `PaymentClosed`, the payee encrypted and erased once
  final, and the owner's additions: a payment over the daily limit is FAILED with the code the third party sees, and
  the payee is gone from the database once the payment is final (`PaymentInitiationE2EIT`). One deviation from the
  plan: the payee's IBAN is a domain value of its own (`CreditorIban`) instead of moving the application's `Iban`
  into the domain, which nothing else needed. **What AI got wrong and how it was caught:**
  - open-banking-service did not send `x-correlation-id` to transfer-service, so the transfer's events would have
    carried a correlation id of their own and the audit trail could not tie them to the customer's authorisation.
    16a made transfer-service read the header but nothing sent it. Found while writing the e2e assertion that the
    transfer's events and `PaymentInitiated` share the authorisation's correlation id; a client interceptor on the
    transfer-service channel sends it, tested on its own.
  - The payee was erased by assigning `null` to fields of `Payment` (PMD `NullAssignment`), and the class had more
    methods than PMD allows. The payee, login, transfer and refusal are now one immutable `PaymentProgress` whose
    steps return a new value; `Consent`'s two access checks became one `requireAccess(scope, now)`.
  - SpotBugs `EI_EXPOSE_REP2` on `PaymentTransfers`: the exclusion for injected collaborators matches names ending in
    Service, Recorder or Step, and the new class followed none; it is `PaymentTransferStep`. The first rename used
    BSD `sed` with `\b`, which matched nothing and left the class name unchanged; the compiler caught it.
  - A test meant to show a payment changed between the expiry job's read and write changed it before the recorder
    read it, so the recorder saw the new version and expired it; the race now happens inside the store's update,
    like the consent test's.
  - A scripted replacement of a fully qualified class name also matched the prefix of a longer one and produced
    `import PaymentIdempotencyKey;`; the compiler caught it. Checkstyle caught a `switch` without `default` over an
    exhaustive enum and long lines, the compiler an ambiguous AssertJ `assertThat` on `TransactionTemplate.execute`.
  - Not an AI mistake, recorded as an incident: in the first full local e2e run `PanelBrowserE2EIT` failed with
    Chromium's "Target crashed" on Keycloak's login page, with the owner's compose stack holding about 3 GB of
    Docker's 7.7 GB next to the tests. 16b changes neither the panel nor that login; the test passed when run again.

- **PR 17: Kubernetes manifests with Kustomize, run locally on kind (ADR-0027).** The six services in a base under
  the restricted Pod Security Standard with network policies, the infrastructure in a kind overlay, a script that
  makes the Secrets from `.env`, and kubeconform in CI (K13a). The owner installed kind and kubeconform and asked to
  stop the compose stack (`docker compose stop`) before the cluster and to delete the cluster after the tests.
  **What the kind run found, and what AI got wrong:**
  - A bug already on main, found because Kubernetes restarts containers: `start-kafka.sh` formatted the storage with
    a new random cluster id on every start, and a restarted container, whose storage is kept, refused to start
    ("Invalid cluster.id"). In compose, `docker compose stop` and then `up` restart the same container, so a stopped
    stack came back without Kafka, although the README says it starts again with its data. Reproduced in a throwaway
    container with main's script before the fix; the script now reuses the existing cluster id, and the compose
    smoke test stops Kafka and starts the same container again.
  - The script's Secret list kept long entries on two lines, and `read -a` reads one line: Redis started without its
    gateway password ("REDIS_GATEWAY_PASSWORD is not set"), as did every Secret's second line. The prerequisite check
    had the same blind spot, so it passed. Lines are joined before they are split now.
  - The read-only root file system stopped Kafka: its start script creates a log directory under the installation
    (`LOG_DIR`), which now points into `/tmp`.
  - A rerun of the script loaded rebuilt images under the same tag, so running pods would keep the old one. Content
    tags taken from the image id fixed that, but every rerun then restarted every pod: the default build attestations
    carry the build time, so the id changed on each build even from cache. Built without attestations, a second run
    with nothing changed now changes no workload (compared by generation).
  - `kind load` cannot load a multi-platform public image from Docker Desktop's containerd image store
    ("content digest not found"); the node now pulls PostgreSQL and Prometheus itself.
  - The first network policy probe reported every allowed path as blocked: curl's `telnet://` holds a connection
    until its time limit, so exit code 28 meant both "connected" and "timed out". The demo data had just used those
    paths, which showed the probe was wrong, not the policies; it now reads curl's connect time.
  - The first wrapper used `timeout`, which macOS does not have.

- **PR 18: k6 load test, money conservation and reconciliation after the load (docs/performance.md).** The owner asked
  for the test in a compose project of its own (`corebank-perf`), removed afterwards with only its volumes; for the
  gateway's limits not to bound the result and never to be loosened silently; for the warm-up to stay out of p95;
  and for machine, duration and a zero-imbalance reconciliation next to the numbers.
  **What the runs found, and what AI got wrong:**
  - A trial run showed an audit trail with 0 records after 228 posted transfers. `docker compose run k6` started the
    container's dependencies again, built the Kafka image (`pull_policy: build`) and recreated Kafka under running
    services. A recreated Kafka is formatted again, without its SCRAM users. audit-service's and
    notification-service's consumers stopped for good on the authentication error and stayed healthy. k6 now runs
    with `--no-deps`, and the script fails when the trail did not grow.
  - The repeated run B recreated Kafka again although nothing had changed. kafka and kafka-init built one image tag,
    and compose labels an image with its service, so the id depended on which build finished last. kafka-init has
    its own tag now, and three `up`s in a row recreated nothing. The first run B, whose consumers were stopped the
    whole time, is not in the results. The consumers' missing retry is left as a known limitation (README).
  - Run A's warm-up had 37 transfers refused with `IDEMPOTENCY_KEY_REUSED`. The keys were built from scenario, VU and
    iteration only, so they repeated the trial run's keys on the same stack. Keys now carry a run id, and the
    script logs the status and error code of every transfer that did not post. The measured phase was not affected.
  - The first measurement of the audit trail's ceiling ended while audit-service was still starting: its count had
    not grown for three samples, which the script took for "caught up". It now waits for the first appended record
    and reads the rate from `recorded_at`.
  - Run B dropped 224 iterations without a warning, during one 2-second transfer. The summary now reports dropped
    iterations of the measured phase.
  - Not an AI mistake: `down -v` left six unnamed volumes of Kafka containers that had been recreated during the
    runs. They were removed by id after checking that no container used them; the `corebank-lite_` volumes were
    compared before and after.

- **Fix after PR 18: consumers that Kafka refuses retry, and an alarm when one is not consuming (`libs/consumers`).**
  The owner asked for two parts:
  - the consumers retry on refused credentials, with a test showing no stop, a resume and no lost event;
  - the stop must not stay silent: a readiness status or an alarm, whichever fits ADR-0018 and ADR-0010, with a
    promtool test.

  The choice was an alarm on a per-consumer gauge, with the reasons in ADR-0018's amendment.
  **What AI got wrong:**
  - The end-to-end test expected the trail to record the transfer's events in their usual order. Read from a backlog
    of several topics, it recorded the approval before the request; Kafka keeps order only within a partition
    (ADR-0007). The test compares them in any order now. The run itself showed what was asked: refused, still
    retrying, accepted again, nothing lost.
  - Before that run, AI did not check whether the owner's compose stack was running. It had told the owner to
    restart the stack after PR 18. Docker's 7.7 GB did not hold both: Docker OOM-killed the owner's Kafka and, in the
    run before, the test's Keycloak. AI stopped and asked the owner. Its memory now says to check `docker ps` before
    every heavy Docker run.
  - SpotBugs flagged the gauge's injected meter registry (`EI_EXPOSE_REP2`); it joined `ScheduledJobMetrics` in the
    exclusion for the shared registry. Checkstyle rejected a `double` in a test helper; the helper returns the gauge.

- **PR 19: close of P1 (README, P4 handover).** The owner approved the plan with three decisions: the demo GIF in a
  separate small PR after this one (it is the costly part), the test table filled from CI's reports on main, and no
  local end-to-end run for a change of documentation only (CI runs it). The owner added what the handover must
  cover: the envelope and the correlation id, the order note of ADR-0011, consents and payments linked to transfers
  by `transferId`, the synthetic data rules, the trusted `OPEN_BANKING` channel, and the consumers' behaviour when
  Kafka refuses them.
  - The README follows the guide's order. Its 330-line "Inside the setup" moved to `docs/inside-the-setup.md`. A
    "P1 status" section lists the acceptance criteria with their evidence.
  - Outdated lines fixed: the diagram's "week 4" gateway and its route to customer-service, which is not deployed;
    the modules still "in progress"; the "end of week 3" test numbers; the limitation "Authentication is being
    introduced in week 4". CLAUDE.md still called the gateway a skeleton.
  - The numbers come from main's CI run after #79: the JaCoCo reports artifact and the build log's test counts.
    They were not measured again locally, because the owner's stack was running and the code had not changed since
    that run.

  **What AI got wrong:** the first draft of the handover said a payment's `PaymentInitiated` shares the correlation
  id of its transfer's events. The transfer is created in another request, so the claim was not backed by the code.
  It was dropped: the payment links to its transfer by `transferId`. A description of `PaymentClosed` that read
  more into the schema than it says was narrowed too. **Caught by:** checking each claim of the handover against the
  schemas and the code before committing.
- **Week 6 summary (2026-12-13).** P1 is complete.
  - **Shipped:** PRs #50 to #79 and this one. They cover:
    - nightly reconciliation and its API;
    - gateway alarms and SonarCloud;
    - the whole system in compose, with only the gateway reaching the services;
    - Kafka over TLS with a SCRAM user per service and ACLs;
    - the limit per client address;
    - the libraries `libs/outbox`, `libs/jobs`, `libs/security` and `libs/consumers`;
    - open-banking-service with consents, account information and payment initiation;
    - Kubernetes manifests for kind;
    - the k6 load test.
  - **Caught by tests and checks rather than by review:**
    - the trace test's timing (#51, #74);
    - a running stack that kept old scripts (#66);
    - containers that lost a recreated peer (#61);
    - kafka-init's slowness (#72);
    - consumers that stopped for good when Kafka refused them, found by the load test (#79).
  - **Recurring AI mistakes:** claims in documentation that the code did not back, and wrong assumptions about
    timing and order across services. The second showed again in the audit trail's order, which `RefusedConsumerE2EIT`
    caught (ADR-0011, amendment).
  - **Process:** heavy Docker runs now start only after checking whether the owner's stack is running, since an
    end-to-end run next to it exhausted Docker's memory.
- **Week 6 progress (2026-12-13):** PRs 1-18 of the plan merged, plus the fix #79 for refused consumers, and PR 19a
  as #80 (README, P1 status, P4 handover); main is green after each. PR 19b, the demo GIF, is left for after the
  owner's weekly usage limit resets (Wednesday); it is neither planned nor started yet.
- **PR 19b: the demo GIF (`scripts/demo-gif.sh`, `docs/demo/demo.gif`).** The owner approved a short scenario of at most
  30 to 40 seconds and a GIF of a few MB. The four scenes: a checker approves a large transfer; a reversal is requested
  with a reason code; a different checker approves it; the audit trail is verified, with a record's masked message.
  The owner's additions:
  - an English caption per scene;
  - no password, token, `.env` value or address parameter in any frame;
  - the ffmpeg image pinned, with its licence in the script's header and here, not in an ADR.

  How it was built:
  - **Recording:** a compose project of its own, `corebank-demo`, deleted by the script when it ends. The owner's
    stack was not running: Docker Desktop itself was off, and AI started it. `docker ps` showed no container and their
    7 volumes untouched.
  - **Browser:** the Playwright image of the end-to-end tests. The browser reaches the panel and Keycloak on
    localhost through a small TCP forwarder in Node, because the realm accepts only the panel's own address and
    keycloak-js needs a secure context.
  - **Captions:** a layer drawn by the scene in the page, cleaner than ffmpeg's drawtext. Font: Liberation Sans from
    the Playwright image (SIL OFL 1.1).
  - **Result:** 30 seconds, 4.5 MB, at 10 frames per second. The video has no address bar. Still frames were checked
    for passwords (dots only), tokens and unmasked data in the audit message.

  **Licence found during the work:** `linuxserver/ffmpeg:9.0.2-cli-ls93` (pinned by digest) is built with
  `--enable-nonfree` (the AAC encoder libfdk_aac) and GPL-3.0 parts. `ffmpeg -L` says it is not legally
  redistributable. The plan had called it GPL. It is only run, never distributed, and the GIF uses no audio. The
  script's header says so.

  **What AI got wrong:**
  - The macOS shell has no `timeout`, so the first run did not start.
  - Playwright removes its output directory, and the mounted directory could not be removed, so the output went one
    level down.
  - The third scene expected an approved reversal to read `APPROVED`. It is `POSTED` at once, because its posting
    moved the money back.
  - The first GIF ran 17 seconds and cut the table's decision buttons off at 1280 pixels. The viewport became 1440
    pixels and the pauses longer.
  - The audit scene showed no masked data until it opened a record's message.

  **Caught by:** the scenes' own assertions and a contact sheet of still frames.
- **README in two languages (after P1).** At the owner's request:
  - the Demo section with the GIF moved right below the introduction;
  - `README.tr.md` is a full Turkish translation that keeps the established technical terms (maker-checker, outbox,
    idempotency), with a short explanation where each first appears, and marks its links to the English ADRs and
    `docs/` as English;
  - a language line links the two files, and the short Turkish summary at the end of the README is gone;
  - CLAUDE.md requires both files to change in the same PR, and `scripts/check-readme-translation.sh` (CI job
    "Documentation checks") fails when their headings differ in number, level or order; it was shown to fail on a
    changed level;
  - the introduction's note on synthetic data stays with the first paragraph, above the Demo section.

  **What AI got wrong:** moving "Inside the setup" out of the README in #80 left two references to "Identity, below"
  and one to "Known limits" pointing at nothing. The translation found them; both files now link to
  `docs/inside-the-setup.md` and to the limitations section.
- **Corrections to README.tr.md after the owner's reading.** The translation had three terminology mistakes:
  - it rendered "unprivileged nginx" as "yetkisiz" (unauthorised); it is "ayrıcalıksız (root olmayan)";
  - it left "funding" untranslated; it is "fon hesapları", with "(funding)" where it first appears;
  - it used "kayıt" both for a ledger posting and for an audit record. They are now "muhasebe kaydı" (posting) and
    "denetim kaydı" (audit record) throughout, with short "kayıt" only where the context is plain, and "ters kayıt"
    for a reversal.

  **Caught by:** the owner's review. The heading check cannot see wording.

## P4: transaction monitoring and IT general controls

- **Plan (2026-12-17).** **Given:** the private project guide (common standards and the P4 section), the P4 handover
  note, CLAUDE.md, this file and the ADRs that P4 builds on (0001, 0010, 0011, 0012, 0014, 0018, 0023, 0025, 0026),
  with the owner's eight points: architecture, personal data, sanctions lists, versioned rules, case management, IT
  general controls, evidence packs with a COBIT 2019 and BDDK mapping, and the optional parts.

  **Checked rather than assumed:**
  - The repository's ruleset requires no approving review, and none of the 84 merged P1 pull requests has one. The
    change management control will report this; the owner decided to accept the risk with a dated, reviewed
    acceptance and compensating controls, shown in the report as accepted, never hidden.
  - The three public sanctions lists (OFAC, UN, EU) name real people, so only synthetic lists in their formats enter
    the repository, whatever their licences say. None of the three states an open licence that could be confirmed.
  - The Kafka client managed by Spring Boot 4.1.3 is 4.2.2 (Apache-2.0); the broker is 4.3.1.

  **Wrong:**
  - The first draft was written without the guide's P4 section, which was not in the repository's private folder.
    It planned six weeks instead of the guide's three, missed rules the guide lists (dormant account, round trips,
    a whitelist for sanctions hits, a risk score, a report draft) and added rules it does not. The owner supplied the
    section and the plan was redone against it.
  - The draft put the IT general controls inside aml-monitor. The owner moved them into a service of their own: a
    control cannot live inside the system it tests, and the Keycloak and GitHub read rights should not sit next to
    personal data (ADR-0028).
  - The draft had one retention period for a case. Erasing its personal fields and keeping its record (rule, version,
    decision, reason, who closed and who approved) are now separate, the record kept for false positives too.

  **Caught by:** the owner's review of the plan.
- **libs/consumers for Kafka Streams (PR 2, ADR-0010 and ADR-0018 amendments).** **Checked rather than assumed:**
  - Spring Kafka 4.1.3 applies every `StreamsBuilderFactoryBeanConfigurer` bean to the factory bean of
    `@EnableKafkaStreams`, which has setters for the state listener and the uncaught exception handler, and also
    `setDeadLetterTopicName` (for aml-monitor's dead-letter topic later).
  - `kafka-streams` 4.2.2 (Apache-2.0) comes from Spring Boot's dependency management; its `rocksdbjni` 10.1.3 is
    dual-licensed Apache-2.0 or GPL-2.0 and is used under Apache-2.0. It is optional in the library, so audit-service
    and notification-service do not get it; a test with Kafka Streams hidden from the class loader shows the library
    still starts without it.

  **Wrong:**
  - The first loop that named an exception's causes guarded against a cause loop by comparing full class names with
    a list of simple names, so it never stopped on a loop. It now walks the chain once with an identity set, and a
    test builds a loop.
  - Every state outside running and rebalancing was logged as a WARN, so every normal shutdown would have written
    one; only the error states warn now.
  - One line was 121 characters long.

  **Caught by:** reading the code again before the tests (the first two) and Checkstyle (the third).
- **aml-monitor skeleton (PR 3, ADR-0028 amendment).** **Given:** the approved plan's PR 3 and the owner's two answers
  of 2026-12-17: the database moves to the PR of its first table, and Kafka rights come with the change that uses them.

  **Checked rather than assumed:**
  - Kafka Streams 4.2.2 has KIP-1034's dead letter queue (`errors.dead.letter.queue.topic.name`), but its built-in
    handlers log the exception's message and write its stack trace into the record. The topology checks envelopes
    itself instead and keeps ADR-0010's headers, line and counter.
  - Testcontainers' Kafka sets the transaction log's replication factor to 1, so exactly once runs in the integration
    tests too. `DetectionIT` checks the dead-letter topic and the deduplication changelog against a real broker, and
    `TransactionMonitoringE2EIT` checks that the application runs over SASL_SSL with nothing but its own ACLs.

  **Wrong:**
  - The test's publication time had microseconds, but Kafka keeps milliseconds.
  - A record nested in an interface is public, so its compact constructor has to be public too.
  - The refused message's record held the exception, a mutable object. It now holds the error type and the reason.
    Its equality still compared the array by reference; it now compares the bytes, and its `toString` names their size
    only, never the content.
  - The reader threw away parse causes, as the old exception did. It now keeps them without their message, as
    notification-service does.
  - Two lines were too long, and a test declared a `double`. One more case made the e2e environment's container
    switch too complex; it is a map lookup now.
  - The root `Dockerfile`'s project list was wrapped with the new project on a line of its own starting with a comma.
    The shell would have passed it as a separate argument, and compose would have built no aml-monitor jar.

  **Caught by:**
  - the topology test (the first);
  - the compiler (the second);
  - SpotBugs (the third, and SonarCloud for the record's equality);
  - PMD (the fourth);
  - Checkstyle (the fifth);
  - reading the diff before the compose run (the last).
- **Synthetic generator (PR 4, ADR-0028 amendment).** **Given:** the approved plan's PR 4: events validated against
  the schemas, deterministic, to files and Kafka. The patterns follow the first week's rules R01 to R04, each with a
  near miss; the patterns of later rules come with those rules.

  **Checked rather than assumed:** no new dependency. Datafaker and the JSON Schema validator were already managed by
  the parent, both under Apache-2.0. The contracts' schema validator ships in their test jar, so the generator keeps a
  copy rather than depending on test code at run time.

  **Wrong:**
  - The label lines were first written from a map whose key order changes with every JVM. The "byte for byte" promise
    would have broken between runs.
  - A Kafka integration test helper compared lists in a way that could never fail.
  - A test expected `00010` to be refused as a bank code, but it has five digits and is a valid format.
  - A test expected an illegal argument for a null amount; the record refuses nulls with a null pointer exception.
  - The new module was added to the reactor but not to the image build's context (`.dockerignore`), so every compose
    build failed to find its pom.
  - Smaller slips: a magic number, two long lines, an ArchUnit predicate above the complexity limit, a local map
    PMD wanted concurrent, and collaborators SpotBugs called exposed. The use case is now a `*Service`, as the
    existing exclusion expects; the adapters have their own exclusion entry.

  **Caught by:**
  - reading the code before the first test (the map, and the helper, which now compares each account's transfers in
    order);
  - the tests themselves (the bank code and the null);
  - CI's compose smoke and upgrade tests (the build context);
  - Checkstyle, PMD and SpotBugs (the smaller slips).
- **Standalone P4 project (PR 5, ADR-0028 amendment).** **Given:** the approved plan's PR 5: `corebank-p4`, a script,
  a CI smoke test and the generator's password. Following the owner's rule that rights and infrastructure come with
  the change that uses them, the project holds Kafka, aml-monitor and the generator only for now.

  **Checked rather than assumed:**
  - Image tags are shared between compose projects. A P1 tag built here would carry this project's labels, and P1's
    next `up` would recreate its broker empty. The P4 project tags its own images.
  - A named volume mounted where the image has no directory belongs to root, which the generator's user cannot write.
    The image now has the directory, owned by that user, and a new volume takes its owner.
  - An e2e test meant to show that an unknown user is refused had used `aml-monitor`, a user that exists since PR 3.
    It passed only because the password was wrong. It now uses the generator's user, which truly does not exist in
    P1's stack.

  **Wrong:**
  - The first way of reading the user list took only its first line (`read -a` with a multi-line string). ShellCheck's
    warning on the same line led to it, and a quick run of both cases confirmed the fix.
  - aml-monitor was made read-only with a tmpfs `/tmp`. Docker mounts a tmpfs without exec, so RocksDB's native
    library could not load, and every stream thread failed and was replaced while health stayed UP, as designed. The
    script's first message hid it: partitions that never committed show no lag, so the sum of the lags was 0. It now
    counts them and prints the group. aml-monitor is no longer read-only, as in P1's stack.
  - The generator's default period ran to 2027-01-01, and the run was on 2026-12-17. aml-monitor writes event time to
    its changelog, and Kafka 4 refuses a timestamp more than an hour ahead of the broker's clock. Every event after
    the run's date failed, and detection stopped there. The default period now lies in the past. The ADR notes the
    same limit for P1's clocks. I first wrote that the consuming alarm reports it. Reading `StreamsConsumerMonitor`
    showed otherwise: every replaced thread sets the gauge back to 1, so the alarm's five minutes start over. The
    ADR now calls it an open limit.

  **Caught by:** reading the existing comment on image tags in `docker-compose.yml` (the tags); thinking through the
  volume before the first run (the owner); ShellCheck (the user list); the new CI smoke job, aml-monitor's own
  warning line (the tmpfs) and the broker's InvalidTimestampException (the period).
- **Rule versions (PR 6a, ADR-0028 amendment).** **Given:** the plan's step 6 (database, rule parameters, `rules.lock`,
  `rule_version`, alert contract and store). I split it into two pull requests, as P1 split its larger steps. This
  one covers the database and the rule versions; the alert contract and the alert store follow in the next.

  **Checked rather than assumed:**
  - A duration's canonical text is Java's `Duration.toString()`, so 90 days reads `PT2160H`. The lock's digests
    were computed outside Java from the same text, and `RulesLockTest` confirmed them.
  - Spring Boot's `spring.config.import` lets an environment variable override a rule parameter. The registration
    check sees the changed digest and stops the start, so an override cannot slip in without a new version.

  **Wrong:** private helper methods named like the record's components (`structuring()`) would have clashed with
  the implicit accessors; renamed before compiling. Checkstyle caught a magic index in the lock reader and a long
  line.
- **Alert contract and store (PR 6b, ADR-0028 amendment).** **Given:** the rest of the plan's step 6.

  **Checked rather than assumed:**
  - An e2e "aml-monitor reads the alerts" case with the console consumer would need a message on an empty topic, and
    any message there would reach the alert store and the audit trail as an invalid event. The case checks the alert
    store's consuming gauge instead: a refused Read sets it to 0.

  **Wrong:**
  - `uniqueItems` in the schema made jsonschema2pojo emit a Jackson 2 annotation that does not compile under
    Jackson 3. Dropped; the domain refuses duplicates instead.
  - The e2e check of the alert store's gauge matched `consumer="alert-store"`. Reading `ConsumerStateMetrics` had
    shown the listener id, but the consumer tag is the container's (`alert-store-0`); the listener id is the
    `listener` tag. The e2e run caught it, with the gauge at 1.0 next to the failed match, and the pattern now uses
    `listener`.
  - I copied notification-service's message log helpers into the alert store, though aml-monitor's detection already
    had the same event-id parsing and dead-letter counter. SonarCloud's duplication gate (3.5% of new lines) caught
    it. Both now use one `DeadLetters` class in `infrastructure.messaging`.
- **Rules R01-R04 (PR 7, ADR-0028 amendment).** **Given:** the plan's step 7, with the owner asleep and told to stop
  on any deviation.

  **Decided and recorded in the ADR rather than asked:** R01, R03 and R04 look at money leaving the account. Each
  transfer counts towards one alert of a rule. An account with no known earlier activity is not called dormant.

  **Caught by the gates, not by me:**
  - PMD's UseConcurrentHashMap, on two plain maps; they became collectors.
  - CPD, on R03 and R04's identical guard. It moved into `LargeTransferRule`.
  - SpotBugs EI_EXPOSE_REP, on `Stream.toList()` results it cannot see are unmodifiable. They became `List.copyOf`.

  **Caught by review before compiling:** adding activities to `MonitoredEvent` in `domain.event` would have made
  `domain.event` and `domain.detection` depend on each other. `MonitoredEvent` moved to `domain.detection`.

- **Labelled evaluation (PR 8, ADR-0028 amendment, `docs/aml-evaluation.md`).** **Given:** the plan's step 8 and
  decision K9: recall of at least 0.90 and precision of at least 0.80 per rule, on a seed of its own, in CI.

  **Decided and recorded rather than asked:** five evaluation seeds instead of one, each held to the bounds. Alerts
  that match their rule's definition on accounts that met two patterns count as false positives, and the tables
  show them apart. The README's table waits for P4's close-out, as the plan says; until then its criterion points to
  the document.

  **Wrong:** the first run of the evaluation, with the service's RocksDB stores, had not finished after eight
  minutes. A thread dump showed the test driver flushing a store checkpoint to disk after every record, about 5,000
  of them. The evaluation now keeps its stores in memory (`DetectionStores`) and runs five seeds in about three
  seconds.

  **Checked rather than assumed:** every false positive, before the document explained them. All came from labelled
  patterns meeting, for example the payer of a pass-through looking dormant because the generator plays no history
  before its period. None came from normal traffic alone. The limits section says what that means for the numbers.
- **Known blind spots (PR 8b, ADR-0028 amendment).** **Given:** the owner's request for blind spots labelled as
  expected misses, reported outside the K9 gate, and for a rule rationale based on typology instead of the generator's
  traffic.

  **Decided with the owner:**
  - Two near misses were evasion themselves (structuring spread over 30 hours, a pass-through after 72 hours). They
    became blind spots, and innocent near misses replaced them.
  - The blind spots made R03 fail K9 on one seed. Its four false positives were payers that looked dormant because the
    generator played no transfers before the period. I measured a 30-day warm-up and asked before keeping it, since
    changing data after a failing gate is close to tuning. The owner chose it, on two conditions: warm-up alerts count
    like any other and are reported (none), and R02, at exactly 0.80 on one seed, is reported as is.

  **Checked rather than assumed:**
  - Every alert on a blind spot, before writing what the "alerted by another rule" column means. All were overlaps
    between patterns, not one rule designed to cover another, and the document says so.
  - R02's false positives. My first wording said they all involved two labelled patterns; tracing them showed that one
    involved a large everyday transfer, and the text was corrected before the commit.

  **Wrong:** an edit script replaced two settings files' content with a doubled copy. The diff showed it before any
  build, and the files were restored from git.


- **A database role per service (PR 8c, ADR-0029).** **Given:** the owner's request to replace ADR-0026's shared
  superuser with a role per service that owns only its database, with an upgrade path that keeps existing data, a
  test that one service's role cannot open another's database, and no password ever printed.

  **Decided with the owner:**
  - `corebank` stays as the administrator under keys of its own, used by no service. ITGC-AR-02 will list it with its
    owner and justification rather than report it as a finding.
  - The known limit (an owner role can disable its own append-only triggers) is written into the ADR with its
    compensating controls. A schema owner role for Flyway apart from a data-only role became an optional P4 PR.
  - `scripts/update-env.sh` moves an existing `.env`, and CI's upgrade test runs it between the two revisions on the
    earlier revision's own `.env`.

  **Checked rather than assumed:**
  - The compensating controls. The plan named the audit chain and `/audit/verify` as the control for any changed row,
    but the chain covers audit records only, not the ledger. The nightly reconciliation catches a ledger change that breaks a balance or
    a posting's sum, but not one made consistently on both lines and both balances. The ADR says exactly that.
  - `REASSIGN OWNED BY corebank` cannot move the objects, because the bootstrap superuser also owns the system
    catalogues. The script hands over the database, the schema and each object one by one.

  **Wrong, and what it cost:** to check that the end-to-end module compiled, AI ran
  `./mvnw -Pe2e -pl e2e-tests -am install -DskipTests` while the owner's compose stack was running. That module skips
  its tests only with `-DskipE2ETests`. The whole suite started, and Docker ran out of memory and killed the owner's
  Kafka (exit 137), the second time after 2026-12-13. Nothing was lost: Kafka kept its storage, and the services'
  outboxes and consumers waited. The owner restarted Kafka. **Change:** CLAUDE.md now says which flag skips what, and
  any Maven command naming the e2e module counts as a heavy Docker run, checked with `docker ps` first.
- **Two unstable end-to-end tests (fix between PR 8c and PR 9, ADR-0028 amendment).** **Given:** the owner's refusal
  to accept "it passed when run again" for the R04 alert test and `ReversalE2EIT`, both of which had failed on CI and
  passed on a re-run. The owner asked for a cause and a fix of each, and for a test that reproduces the R04 race every
  time.

  **Found:**
  - The R04 test failed whenever the transfer reached detection before the account's opening. The two events come
    through two services' relays, on different topics, so nothing orders them. R04 then saw a transfer of an account
    with no opening, and nothing looked at the transfer again. In production that is a missed alert, not a flaky
    test.
  - `ReversalE2EIT` compared the audit chain's order with the business order. The chain keeps events in the order
    they arrive; the three reversal events are on three topics. Five more audit assertions in the end-to-end tests
    did the same across topics. None compared events of one topic and key, whose order is kept.

  **Decided with the owner:** of three options, the late opening makes the rules that need it evaluate the account's
  remembered transfers again (option B); holding transfers until their opening arrives and Kafka Streams'
  `max.task.idle.ms` alone were rejected. The owner added metrics for how often the race happens and the alerts it
  would have cost, `aml_late_opening_reevaluations_total` and `aml_late_opening_alerts_total{rule}`.

  **Checked rather than assumed:**
  - The labelled evaluation, with every opening delivered after its account's first transfer, loses all 60 R04
    patterns without the fix (measured once with the evaluation switched off) and none with it. The other rules'
    alerts are the same in both orders.
  - The late alert is the same alert as one raised in time: same alert id and same event id. A test pins that,
    because the alert store and the audit trail deduplicate by those ids.
  - The audit API lists records newest first in chain order, which stays true across topics. Its test now checks the
    order of sequence numbers instead of event types.

  **Wrong:** a test helper read the late-opening alert counter with `get`, which fails when no rule needs the
  opening. The control run without re-evaluation found it. The helper now uses `find`.
- **Personal data in transaction monitoring (PR 9, ADR-0030).** **Given:** the plan's section on personal data and
  the owner's two decisions. First, hold every transfer's parties encrypted for a short time and keep those of
  alerted transfers. The owner added four conditions: the hold is checked against the rule windows at startup;
  overdue rows and a job that does not run are alarmed; IBANs are searched by HMAC only; and the ADR states the
  minimisation rationale and why asking transfer-service was rejected. Second, ship the erase mechanism now and the
  periods with the cases (PR 16).

  **Changed from the proposal, and why:** the proposal had the alert store copy the parties when it stores an alert.
  Detection and the holding consumer run apart, so the parties may arrive after the alert, the same kind of race as
  the late R04 opening. A job that copies after both have committed needs no order between them. Parties that can no
  longer arrive are marked `UNAVAILABLE`, counted and alarmed rather than silently missing.

  **Checked rather than assumed:**
  - The startup check uses the detector's own memory (the longest rule window of the rules in force), not a copy of
    the number. A rule window made longer in `aml-rules.yml` therefore stops the start until the hold is longer.
  - The database, not only the code, refuses a half-erased row, a deleted row and every state change but the two
    allowed ones; `PersonalDataIT` runs each refused statement.
  - The new consumer needs no new Kafka grant: the topic and the group prefix were already granted. The end-to-end
    test pins that it consumes as aml-monitor's user.
  - The compose upgrade test starts from the previous revision's `.env`, which has no AML keys, so
    `scripts/update-env.sh` adds them when they have no value and never replaces one.

  **Wrong:** Checkstyle caught an unused import left by moving the event readers to `messaging`, and `double` in a
  test helper reading Micrometer values (now `long`). PMD caught a nested record declared before the class's fields.
- **Synthetic sanctions lists (PR 10, ADR-0031).** **Given:** the plan's section on sanctions lists and the owner's
  decision K5: only synthetic lists, in each publisher's real XML format, and no download command.

  **Decided here, and written in ADR-0031:** vessels and aircraft are left out of OFAC's list, and weak or
  low-quality aliases out of all three, as their publishers advise. A list that cannot be used stops the start, as an
  invalid rule parameter does. A version is named by its source and file digest, so a file loaded by several
  instances is one version.

  **Checked rather than assumed:**
  - The readers refuse a `DOCTYPE`. A test feeds each one a file that declares an external entity.
  - OFAC's `Record_Count` is compared with every entry in the file, before vessels and aircraft are left out.

  **Wrong:** PMD refused an `EnumMap` filled in a loop and an unused row-number parameter; the loader now builds its
  maps with streams.

  **Not run locally:** the owner's stack was running, with 4.7 of Docker's 7.7 GiB in use, so the Testcontainers
  ITs and the end-to-end tests ran only in CI (memory "Heavy Docker runs"). Locally: unit tests and every quality gate.
- **Name normalisation and the match threshold (PR 11, ADR-0031).** **Given:** the plan's normalisation steps, K8
  (word-by-word Jaro-Winkler from Apache Commons Text behind a port) and a threshold chosen from a precision and recall
  curve over a labelled variant set.

  **Decided here, and written in ADR-0031:** one missing word (a middle name) is forgiven, a second is not; among
  thresholds of equal recall and precision the lowest is taken; the variant set's kinds and its seed.

  **Wrong, and caught by the curve:**
  - The first matcher forgave one missing word whatever the name's length, so a given name alone matched every listed
    alias of two words with 1.0. The curve showed nine such false positives; a name of one word is now forgiven
    nothing, and `NameMatcherTest` pins it.
  - The first variant set put every typo in the longest word, where Jaro-Winkler barely notices it: recall was 1.000 up
    to a threshold of 0.98, and the rule would have picked 0.98, which a second typo in a short word defeats. Typos
    now fall in any word, two-typo variants and similar surnames were added, and the curve has a shape.
  - The generator misspelt a company form (`A.Ş.` as `A.SS.`), a variant no clerk produces; typos now fall only in
    words of letters.

  **Not run locally:** as for PR 10, the owner's stack was running; the ITs and the end-to-end tests ran only in CI.
- **Rule R06, round trips (PR 13, ADR-0028 and ADR-0030 amendments).** **Given:** the plan's step 13 (A to B to A,
  window and returned share in YAML) and the owner's night rules.

  **Stopped for the owner, and why:** with round trips in the traffic, R02 fell to a precision of 0.75 on two seeds,
  below its bound, through accounts on the other side of two patterns. The evaluation document said the bound would
  not move for R02, so the run stopped with the work pushed as WIP. An attempt to keep the round trip's other account
  out of other patterns helped but did not lift R02 enough, and a bank twice the size did not either.

  **Decided by the owner:** an alert triggered only by labelled patterns' events is a pattern overlap, neither a true
  nor a false positive, while one normal event keeps it a false positive; the earlier precision stays beside the new
  one, not held to the bound, with the reason and the earlier figures in `docs/aml-evaluation.md`. Separating the
  patterns in the generator and a stricter R02 were both rejected. The keep-apart attempt above was undone with them.

  **Wrong, and corrected by the owner:** the first R06 window was 32 hours, chosen so that the 48-hour party hold
  still covered it. That ran the dependency backwards: a rule's window comes from its typology (money back within one
  to three days, so 72 hours), and the hold is derived from the longest window (now 96 hours, ADR-0030). Slower round
  trips are a blind spot, measured rather than hidden by a short window.

  **Missed, and caught by an integration test:** `PersonalDataIT` moved time three days ahead to pass the hold; with
  a 96-hour hold that is no longer past it. The unit tests passed, and the change was pushed before the ITs ran
  locally; `PersonalDataIT` caught it, and it now moves five days ahead.

  **Checked rather than assumed:** each of R02's three false positives and eleven overlaps was traced to its
  triggering transfers before the document described them; one false positive is the unlabelled middle hop of a
  round trip through a third account, which the strict definition keeps a false positive.
- **Customer risk score (PR 14, ADR-0028 amendment).** **Given:** the plan's step 14 and decision K20 (rule weight
  times decay, breakdown stored), with the owner asleep.

  **Decided here, and written in ADR-0028:** an exponential decay with a versioned half-life of 90 days (a proposal
  for compliance); the customer from a consumer of its own that reads only ids from `AccountOpened`; the latest score
  per customer, replaced with its breakdown by an hourly job, because a decaying score has no lasting value of its
  own; an alert of a future window counts in full; no event and no API yet.

  **Wrong, and caught by the gates:**
  - The first calculation service called its own `@Transactional` method for each customer, so Spring's proxy would
    have opened no transaction; the job now calls the service once per customer. No test caught this: it was seen
    in review before the integration test was written.
  - The first breakdown test had two contributions of the same size, whose order depends on random alert ids;
    it failed on the first run and now has distinct weights.
  - ArchUnit refused the new consumer outside the packages allowed to know Kafka and the contracts; the list now
    names it, and the JSON envelope check shared with the parties' reader moved to `messaging` instead of a copy.
- **The token's user in libs/security (refactor before PR 15).** **Given:** the owner's decision after SonarCloud
  counted aml-monitor's copy of audit-service's token converter as duplication: a copied technical class moves into
  the library (ADR-0001), and every service uses it. `TokenSubjects` holds the one rule the copies shared (a usable
  user id, never `system:`), `UserTokenConverter` the converter audit-service and aml-monitor need. account-service
  and open-banking-service keep converters of their own, since they read a customer id or a third party's client, and
  take the user from `TokenSubjects`; open-banking-service so also refuses a subject that is not a usable actor id,
  as the others already did. transfer-service applies the same rule through its domain `UserId`, the gateway is
  reactive and keeps its own (CLAUDE.md).
- **AML roles and aml-monitor's gateway route (PR 15, ADR-0028 amendment).** **Given:** the plan's step 15 (roles,
  synthetic staff, `RealmExportE2EIT`, the gateway route, aml-monitor's audience check, persona passwords in `.env`,
  no service account), with the owner asleep; open with green CI, not merged.

  **Decided here, and written in ADR-0028:** one password for the AML staff apart from the demo password; two
  analysts and one supervisor; the AML roles kept apart from every transfer role in the realm check; the risk score
  read as the route's first endpoint, since a route with nothing behind it could not be tested; the panel's client
  left without the aml-monitor audience until the panel has AML screens.

  **Wrong, and caught by the gates:** SpotBugs refused the response record that kept the caller's list (now copied);
  PMD found the customer id parameter name repeated five times in the score repository; two lines were too long.
- **Rule R05, sanctions screening in detection (PR 12a, ADR-0031 amendment).** **Given:** the owner's split of PR 12
  into three, the target account for a beneficiary match, the calibrated threshold and, after the measurement below,
  an alert for every match with precision per account and listed entry and a grouping key for cases.

  **Decided here, and written in ADR-0031:** screening without state; the weight 2.00, for compliance to confirm; the
  list as part of the grouping key, since an entry's id is unique only within its list; no blind-spot or overlap
  exemption for a name match.

  **Wrong, and caught:**
  - The labelled evaluation failed at a precision of 0.545 on one seed: one ordinary customer whose name resembles a
    listed one raised 20 alerts. The question first put to the owner named the wrong seed; reading the test report
    seed by seed corrected it before the decision.
  - The contract test refused an explicit `null` for the new optional field, which the generated DTOs always write;
    the schema now allows it and the reader treats it as absent.
- **A Kafka right promised and never granted (fix, 2026-12-23).** ADR-0028's table gives aml-monitor Delete on its
  internal topics. The skeleton (PR 3) left it out on purpose, "since the topology has no repartition topic yet"; the
  first rules (PR 7) added that topic and forgot the right. Kafka Streams creates it with unlimited retention and
  deletes what it has consumed, so every deletion was refused and the topic only grew.

  **Not caught by any gate:** detection worked, every test passed, and the 33 ERROR lines of one end-to-end run were
  read only while an unrelated failure was investigated. A right put off needs a test that fails when it falls due.

  **Now pinned:** `KafkaAccessControlE2EIT` checks that aml-monitor may delete records of its own internal topic and
  not of a transfer topic, and `TransactionMonitoringE2EIT` that consumed records do leave the repartition topic and
  that Kafka refused aml-monitor nothing.
- **End-to-end tests across midnight (test fix).** Not a wrong rule but a wrong assumption in a test, found when
  `main`'s run after PR 12a failed: `PanelBrowserE2EIT` requested its transfer at about 23:59 in Istanbul, then built
  the panel's and the browser's images, and the browser approved it at 00:00:00.576. transfer-service answered 409
  `APPROVAL_EXPIRED`, as it must. The same code had passed on the PR earlier that evening.

  **Fixed:** the images are built before the request, and `BusinessDay` waits for the next business day if less than
  four minutes of the current one are left; the browser run is stopped after three. The time zone is read from
  transfer-service's `application.yml`. The other tests that approve a transfer (`AuthenticationE2EIT`,
  `PaymentInitiationE2EIT`, `RecoveryAfterRestartE2EIT`, `ReversalE2EIT`) and the daily limit test, whose third
  payment would pass on a new day, had the same gap for a second or two and make the same call. A reversal has no
  approval day, and transfers below the threshold are approved in the request itself, so those tests stay as they are.

  **Rejected:** retrying the approval after a 409, which would also hide a real one. `BusinessDayTest` checks the
  decision with a fixed clock; the e2e module had no unit tests, and `-DskipTests` in the CI job would have skipped it
  silently, so its Surefire now follows `skipE2ETests` as Failsafe does.
- **The sanctions whitelist (P4, PR 12b, 2026-12-23).**
  - The listing of whitelist entries by status had broken SQL: a text block drops its common indentation, so the
    space meant to separate the column list from `FROM` was gone (`revoked_atFROM`). It compiled, and the API and use
    case tests passed, because they run on an in-memory port. **Caught by** `WhitelistIT` on PostgreSQL.
  - The first integration run of the change did not run at all: it was started from a partial copy of the repository
    that Maven refused to build. The reports of an older run were still in the copy and showed no failure. Noticed
    because `WhitelistIT` was missing from them; the reports are now deleted before such a run.
- **The best match hid a second one (P4, found 2026-12-23).** PR 12a reported only the listed entry a name matched best
  and said so as a known limit. PR 12b's whitelist then made that limit a gap: approving the best match also silenced
  every other entry the same name reached. No test failed, because each step did what its own description said. **Found**
  while re-screening (PR 12c) needed every match, by asking what a whitelisted best match leaves unsaid; fixed in a
  change of its own, with a test for a whitelisted entry beside a second one.
- **Alert triage and cases (P4, PR 16a, 2026-12-23).**
  - A search and replace that turned constructor calls into a factory method also changed the factory itself, which then
    called itself without end. It compiled. **Caught by** the first unit test that made a note.
  - An integration run reported success without running a test: `-DskipTests` skips Failsafe's tests as well as
    Surefire's. Noticed because the log had no "Tests run" line; the tests then ran, and two of them failed, both
    because of the tests' own data. A green exit code is read together with the number of tests that ran.
  - **Decided by asking, not by assuming:** the plan let one analyst dismiss any alert. For sanctions alerts that would
    have been a way around the whitelist's second person, so the owner was asked before any code was written.
- **Opening personal data and erasing it (P4, PR 16b, 2026-12-23).**
  - ADR-0030 said that closing a case sets when its parties are erased. Written that way, parties kept after the closure
    would never have been erased, and a transfer named by a second, open alert would have lost its parties under the
    analyst's hands. **Found** while designing the change; the time is now derived from all decisions, with a test for
    each of the two cases.
  - A first version passed the end of the alert's window as the time of the transfer, because the class it reused wanted
    one and the table has none. Replaced by a value that has no time, before anything could read the wrong one.
- **A case that saw too little (P4, 2026-12-23).** PR 16a made a case about one account and named the reason: an alert
  can arrive before its account's customer is known. That kept a blind spot of detection alive in the investigation, and
  a closure could be approved while new alerts on the same customer waited unseen. The ADR listed both as consequences;
  no test could fail, because the code did what it said. **Found by** the owner's review of the decisions. The reason
  given turned out to be weak: reading the customer when it is needed, instead of storing it, answers it.
- **AML screens (P4, PR 17, 2026-12-23).** The AML API returned amounts as JSON numbers, so a browser would have shown
  `1500.00` as `1500`; its tests compared numbers and passed. **Found** when the panel's rule for amounts (strings only)
  met the API. Amounts, scores and similarities are strings now.
- **Repeats held up a closure for good (P4, 2026-12-23).** Two rules, each sensible alone, met: a case that waits for
  approval takes nothing, and no closure is approved over an undecided alert. A customer paid by a listed name every day
  could never have had a case closed. No test failed, because each rule had its own; **found** by the owner reading the
  PR's summary. Repeats join the waiting case now, and a test runs the two rules together.
- **Evidence packs (P4, PR 18, 2026-12-23).** The report's line wrapping never ended on a word longer than a line: it
  broke at the last space, found the one in its own indent, and made no progress until the memory was full. No id or
  digest is that long, so no case would have shown it. **Caught by** a unit test with a word of 250 letters.
- **A pack without the reason (P4, 2026-12-23).** The first evidence packs left out every note, because a pack must not
  change and a note may have to be erased. That kept both rules and missed the point: the pack said what was decided and
  not why. **Found by** the owner reading the PR's summary. A key per case answers it: the text goes in encrypted, and
  destroying the key erases it without touching the pack.
- **Two records that waited for each other's data (P4, 2026-12-23).** The first query for due case records let a case go
  if another alert still named its transfer. Two due cases on one transfer would each have pointed at the other, and the
  batch would have failed at the parties nobody had erased. **Found** by rereading the query before the first run; the
  condition asks for an alert that is not due itself now, and the case was tried on a scratch database.
- **One key for two kinds of data (P4, 2026-12-24).** The encrypted part of an evidence pack had the notes and the parties
  under one key, so the stricter rule of the parties applied to both: after 90 days a false positive's pack no longer said
  why it was closed, although the case record did, and an auditor could read the reason only through the staff they audit.
  Every test passed, and the summary even listed both effects. **Found by** the owner, who saw that they broke an earlier
  decision (auditors open notes, never parties). The parts have a file and a key each now.
- **A rule at one of two doors (P4, 2026-12-24).** Auditors were held to `AUDIT_SAMPLING` for the key of a pack's notes, while
  the API still opened the same notes to them for any reason; a test even pinned that. The AI had named the difference as
  a remark instead of closing it. **Decided by** the owner: the same data, the same rule. The rule is now part of who
  reads (`DataReader`), not of one endpoint.
- **A test that stopped Kafka alone (P4, 2026-12-24).** The compose smoke test stopped only Kafka and called it "as
  after a stop of the whole stack". With detection running that can leave a transaction open for good, and one CI run
  in many raised no alert. The AI's first proposal, to stop aml-monitor first during an update, would not have helped,
  because an update throws Kafka's log away. The owner asked for the cause to be proven before anything was fixed and
  suspected that Kafka had been killed after 10 seconds; its log showed an orderly stop. **Found by** repeating the
  stop outside Docker until it happened again.
- **A refusal that answers a question (P4, 2026-12-24).** Refusing notes that name a party told the writer that a
  guessed name was right, without a trace; the AI had listed it as an accepted limit. **Decided by** the owner: what
  works like an opening is recorded like one.
- **A start that threw Kafka's log away (P4, 2026-12-24).** README and the smoke test said that `docker compose up`
  after a stop keeps Kafka's data. With CI's Compose 2.38.2 it made a new container, and the test's message still said
  "on its own storage". **Caught by** the same test once aml-monitor was stopped too: it started without its topics
  and raised no alert. The AI had tried the stop order only with its own newer Compose, where the fault is fixed.
- **A decision nobody took again (P4, 2026-12-24).** ADR-0025 let Kafka's data go with its container, which was right for
  P1. P4 then put windows of 72 hours, the whitelist and the dead letters there, and the AI wrote "if the topic is lost,
  every match alerts again; no job does that yet" as a limit, although every update lost the topic. The upgrade test
  counted accounts and never asked what Kafka still had. **Found by** the owner asking whether this was a decision.
- **"No published report was found" (P4, 2026-12-24).** The AI wrote that about Kafka's lost transaction markers after too
  short a search; KAFKA-20734 describes them. **Found by** the owner asking to search Kafka's issue tracker before
  reporting anything. Not finding something is a statement about the search, and the ADR now names the issue.
- **An option dropped with its reason (P4, 2026-12-24).** `--no-recreate` was in README's start command to keep Kafka's data.
  Once Kafka had a volume (#124), the AI removed the option as no longer needed. Without it compose also made
  aml-monitor anew, whose settings name the commit only when the shell does, so later evidence packs would have named
  the revision `unknown`. No test starts a stopped stack without that variable. **Found by** the AI itself in the next
  change, comparing the configuration compose computes with and without it (#126).
- **A right in the realm file that opened nothing (P4, 2026-12-24).** The AI gave itgc-controls' client `view-users` and
  `view-events` and wrote a test that reads both from the realm file. The test would have passed and the first control
  would have failed: since 26.8 Keycloak's admin API also asks for the scope `kc-admin-api`, which a client of one's own
  does not have. **Found by** trying the realm against a running Keycloak before the end-to-end run. Only this client
  may ask for the scope now, and the end-to-end test reads and tries to change the realm with a real token (ADR-0033).
- **An auditor's role on a machine (P4, 2026-12-24).** The AI gave itgc-controls' service account `AUDIT_READ`, because the
  handover note proposed it before that role could open notes (#107, #122). The realm test pinned it as intended.
  **Found by** the owner's review: only the audience kept a machine from the reasons of decisions. The service has a role
  of its own now, and aml-monitor gives roles to people only. The first idea for that check, Keycloak's `client_id`
  claim, would have refused nothing: a look at real tokens showed that this realm's service accounts do not carry it.
- **A 200 that proved nothing (P4, 2026-12-25).** The AI's instructions for the owner's read-only GitHub token ended with
  a check: five addresses must answer 200. This repository is public, so they answer 200 without a token as well, and a
  token GitHub ignored would have passed. **Caught by** the owner, who looked at the request limit and the expiry in the
  headers instead. The instructions now say so, and ITGC-CM-01 checks both on every answer: a run whose token did not
  count is `SOURCE_UNAVAILABLE`, not a clean one (ADR-0033).
- **A control behind a network without a way out (P4, 2026-12-25).** The plan for ITGC-CM-01 named a token, an adapter and
  a fixture, and every test of them would have passed. The service sits on compose's internal network, so in the real
  stack no request would ever have left it, and the control would have reported `NO_ANSWER` for good. **Found by** the AI
  reading the compose file before writing the adapter; the service has a network of its own for this now.
- **"All since #56" was one too many (P4, 2026-12-25).** The AI wrote into ADR-0033 that the first risk acceptance covers
  every pull request since SonarCloud's first analysis. **Caught by** replaying GitHub's real answers through the control
  before opening the pull request: #57 was cut from a branch without the analysis, so its compensating control does not
  hold and it stays `OPEN`. The test of each compensating control for each finding is what tells them apart.
- **A date the audited could write (P4, 2026-12-25).** For the audit period the obvious time of a change was its commit's
  date, which the adapter already read. Whoever pushes past the pull requests writes that date and could have moved the
  push to before the period. **Found by** the AI asking who sets each field, before writing the split: a push is now dated
  by the pull request merged on top of it. The same look showed that the adapter lost GitHub's order of the commits, which
  this needs. A seeded violation, dated back on purpose, holds it.
- **Test events shaped like the code that reads them (P4, 2026-12-25).** The AI wrote the reader of the transfer events for
  itgc-controls from memory, with the maker inside an object `transfer`, which the contract does not have. Test events
  written the same way would have passed, and in the real stack every transfer would have gone to the dead-letter topic.
  **Found by** the AI opening the contract before writing the tests' events. The integration test now checks each of its
  events against the published schema before it sends it, and the end-to-end test looks for a real transfer.
- **The first request paid for the connection (P4, 2026-12-26).** Since week 2 transfer-service gave Redis one second and
  connected on the first request; nobody had asked how long a cold first connection takes. **Caught by** the end-to-end
  tests on `main`, once in months of runs: the first transfer got a 503 although Redis was up. The log that would have
  proved it was gone, because a later test had replaced the container, so the cause was measured instead (0.14 s on a
  fast machine, 0.8 s on a slowed one, then 1 to 5 ms). The service connects while it starts now, and the end-to-end
  tests keep the log of every container they kill.
- **A check that read nothing and called it zero (P4, 2026-12-26).** The AI's Kafka continuity check counted suppressed
  matches with a console consumer that had four seconds, three of which go to joining its group. On a slow CI machine it
  ended before it read anything, and the script took the empty answer for "no suppression". **Caught by** the upgrade test
  on `main`: the broker's log showed 14 reads in a row that left their group within 0.1 s of joining it. Read as the
  count before, the same zero could have let a lost suppression pass. A topic that holds messages and reads as empty is
  read again now, and it fails the check by its own name if it stays unreadable.
- **A field that holds what somebody typed (P4, 2026-12-27).** The plan for Keycloak's events said "ids and codes only" and
  counted the client's id among the ids. **Found by** the AI trying every refused login against a throwaway Keycloak
  before writing the reader: with an unknown client, Keycloak puts the typed text into that field, and a person's name
  would have gone into a trail nobody can delete from. The field is withheld then, and the end-to-end test types a name
  there and looks for it in the records and in every service's log.
- **A key changed by mistake and changed back (P4, 2026-12-28).** The index of the audit trail by subject was kept when
  the service ran with another key for a while. With the first key back, it would have become active again without the
  records written in between, and a search would have missed them. **Found by** the AI reading its own code again before
  the pull request; every test had passed. An index with another key is now retired as soon as the new one starts, with a
  unit and an integration test, and what is left of the gap is a limit in ADR-0039 that ITGC-OPS-02 finds.
- **A speed-up that treated the symptom (P4, 2026-12-28).** On 2026-12-10 the AI made Kafka's set-up faster by running its
  calls side by side and left one JVM per topic. The time then grew with every topic P4 added, from 41 seconds in CI to
  two minutes. **Caught by** the end-to-end tests' limit, which had been kept on purpose and failed a pull request that
  had nothing to do with Kafka. One process does all of it now. Comparing Kafka's metadata log before and after also
  showed something nobody had noticed: every start had written all passwords again.
- **A test that read faster than the broker (P4, 2026-12-28).** The AI's test of that set-up read the grants right after
  writing them. Kafka confirms a change before it shows it to a reader, usually milliseconds later. Every run had passed,
  the pull request's too. **Caught by** the build on `main`, one merge later. On a broker with less than half a CPU the
  old test failed 6 times in 40; the corrected one, which waits until the broker shows what was written, never did.
- **A clean verdict on nothing (P4, 2026-12-31).** The AI's framework for the controls called a run `EFFECTIVE` whenever it
  had no finding, also when there had been nothing to test, although "never a clean one" was written for every source that
  cannot be read. **Found by** the AI asking, for each control, what it would say in a stack without P1: three of nine
  would have passed over an empty population. No test had asked, and one end-to-end test accepted it. Such a run gives no
  verdict now, and the test fails on a clean verdict on nothing.
- **A caption that did not fit its picture (P4, 2026-12-31).** The first recording of the demo passed every step. Its first
  scene said "a payment to a name on a sanctions list" and opened the alert about that account's opening: no transfer,
  0.00 TRY. The Grafana picture of the same run still showed two controls without a verdict that the control report beside
  it called `EFFECTIVE`, because their metrics are read once a minute. **Found by** the AI looking at the pictures instead
  of at the green test. The scene now opens the alert with the payment's amount, and the dashboard is photographed only
  once it shows the latest run.
- **A second table that would have hidden a gap (P4, 2026-12-31).** The new README lists the nine controls twice. The check
  of the mapping table looked for a line that starts with the control's id, so a control missing from the mapping would
  have passed because of the other table. **Found by** the AI asking what else in the file matches; the check now reads the
  rows of its own table, and a row deleted on purpose fails it.
- **P4's close-out (2026-12-31).** The owner set the reader (an IT audit manager or a technical lead with five minutes), the
  order and the content. Eight controls without a verdict are now in the first table a reader
  sees; the plan the owner approved keeps them and says directly above why that is right. The numbers in the READMEs are compared with their sources in
  CI, so a new measurement cannot leave an old table behind.
