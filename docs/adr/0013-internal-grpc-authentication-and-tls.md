# ADR-0013: The internal gRPC API needs TLS and transfer-service's service account token

- **Status:** Accepted
- **Date:** 2026-12-05

## Context

ADR-0004 left account-service's internal gRPC API (port `9090`) in plaintext and open to any caller that could reach
it. That API moves money: whoever reaches the port can post between any two accounts. ADR-0012 introduced Keycloak,
the realm role `LEDGER_POSTING`, held only by the service account of the `transfer-service` client, and the endpoint
rule "gRPC `corebank.ledger.v1.LedgerService/*` needs `LEDGER_POSTING`". This ADR decides how the caller proves who it
is, how the channel is protected, and what happens when either fails.

## Decision

**The channel is server-side TLS.** account-service serves gRPC only over TLS (`spring.grpc.server.ssl`, PEM bundle
`grpc-server`); a plaintext client fails the handshake before any call. transfer-service trusts exactly one CA, the
one in its `grpc-account-service` bundle, not the JVM's default trust store, and checks that the certificate names
the host it dialled (`account-service` in containers, `localhost` for a local run).

**The caller's identity is the token.** transfer-service asks Keycloak for a client credentials token of its
confidential client `transfer-service` and sends it as `authorization: Bearer ...` on every call. The token's subject
is the service account's id, its realm role `LEDGER_POSTING`, its audience `account-service`. account-service checks
it with the same decoder as its HTTP API (signature, issuer, audience `account-service`, expiry, no `system:`
subject) and requires `LEDGER_POSTING` on every method, reflection and health included (since 2026-12-10 the two
lookups also accept `ACCOUNT_LOOKUP`, see the amendment). The token interceptor is
attached to the `account-service` channel alone, so the token can never be sent to another gRPC target.

| Failure on account-service | gRPC status | `ErrorInfo` reason |
| --- | --- | --- |
| no token, invalid, expired, wrong audience or issuer, `system:` subject | `UNAUTHENTICATED` | `UNAUTHENTICATED` |
| valid token without the method's role (`LEDGER_POSTING`; for a lookup also `ACCOUNT_LOOKUP`) | `PERMISSION_DENIED` | `FORBIDDEN` |
| the realm's signing keys cannot be fetched | `UNAVAILABLE` | `TOKEN_VERIFICATION_UNAVAILABLE` |

None of these is a definite rejection under ADR-0004, and none repeats what the token contained.

**One token per lifetime.** The token is cached and requested again only when it expires within
`refresh-before-expiry` (60 s; tokens live 5 minutes), so Keycloak sees one request about every four minutes, not one
per call. Spring gRPC's `ClientCredentialsTokenSupplier` requests a new token for every call, so transfer-service
uses Spring Security's authorized client manager instead. The token request has its own connect and read timeouts
(1 s each); Spring Security's default client would wait for Keycloak without limit, inside a transfer request.

**Without a token nothing is sent.** If Keycloak refuses, errors or does not answer, the call fails before it leaves
transfer-service, as `UNAVAILABLE` without account-service's `ErrorInfo`, and one ERROR line names the exception type
only. ADR-0004 and ADR-0005 then apply unchanged:

- A posting's outcome is unknown: the transfer stays `APPROVED`, the request answers 202, and the posting recovery
  job retries it with the same posting id. Every attempt without a token counts as an attempt, with the usual
  backoff (1, 2, 4 ... minutes, then hourly); after `max-attempts` the transfer is flagged `RECOVERY_EXHAUSTED`.
- An account lookup answers 503 `ACCOUNT_SERVICE_UNAVAILABLE`; nothing is recorded and no limit is reserved.

A token that account-service refuses (`UNAUTHENTICATED`, `PERMISSION_DENIED`) is handled the same way and also writes
an ERROR line, because it means a configuration fault (wrong secret, role or audience) that retries will not fix.

**Development PKI.** `infra/tls/generate-dev-certs.sh` creates an EC P-256 CA (365 days) and an account-service
certificate (90 days, names `account-service`, `localhost`, `127.0.0.1`) in `infra/tls/generated/`. The directory is
in `.gitignore`, and the secret scan's private-key rule is the second guard. `docker compose up` runs the script as
the one-shot service `certs-init` (in the Kafka image, which ships OpenSSL), so a host needs no OpenSSL of its own.
The script keeps valid files and replaces a certificate that expires within 14 days; a renewed server certificate
keeps the CA, so transfer-service needs no change. Tests issue their certificates in memory with Bouncy Castle (a test
dependency); the end-to-end run uses the script itself.

## Why not mTLS

- **Identity and authorisation belong to the token.** A token carries a role per caller and is checked per method,
  with the same Keycloak model as users (ADR-0012). A client certificate proves a name; turning that name into rights
  needs a second mapping that would have to be kept in step with Keycloak.
- **TLS here protects the channel and authenticates the server.** It keeps the bearer token and the posting data from
  being read or changed on the network, and tells transfer-service it talks to the real account-service. Client
  authentication is the token's job.
- **Client certificates are platform work.** Every caller needs a certificate, with issuance, rotation and revocation
  (CRL or OCSP). In production a service mesh (for example OpenShift Service Mesh) or cert-manager adds mTLS below the
  application without code; the token check stays as a second, independent layer.
- **A stolen credential lives shorter.** A leaked token is valid for at most 5 minutes; a leaked client key for the
  certificate's whole lifetime.

| | Server TLS + client credentials token (chosen) | mTLS only | mTLS + token |
| --- | --- | --- | --- |
| Who the caller is | Keycloak service account, per-method role | certificate name, separate mapping | both |
| Set-up now | Keycloak exists; one CA and one server certificate | a certificate per service, rotation, revocation | both |
| Runtime dependency | Keycloak to get a token (cached) | none | Keycloak |
| Leaked credential | token, at most 5 minutes | key, until the certificate expires | both needed |
| Production | kept; the platform's mTLS is added below | from the platform | the target state |

A token without TLS was rejected: anyone on the network could read the bearer token and replay it for its lifetime.

## Consequences

- Nobody can post through `9090` without the service account's token, and nobody can read or change a call on the
  network.
- Keycloak becomes a dependency of postings as well as of user requests. A cached token bridges short outages; a
  longer one turns postings into unknown outcomes that recovery completes once Keycloak is back.
- A local run needs the development certificates (`docker compose up` creates them) and `TRANSFER_SERVICE_CLIENT_SECRET`
  in `.env`, which the realm import already used. `grpcurl` needs the CA and a service account token (README).

## Known limits

- **Certificate lifetime and renewal.** The development server certificate lives 90 days, the CA 365 days. Running the
  script again (or `docker compose up`) renews a certificate that expires within 14 days, but the services read the
  PEM files only at startup, so a renewed certificate takes effect after a restart of account-service (after a CA
  renewal, of transfer-service too). An expired certificate fails every call, so postings become unknown outcomes and
  lookups answer 503; `CorebankCertificateExpiring` warns 14 days before, from the certificate a service has loaded,
  not the file on disk, so it stays until the restart (ADR-0018). In production cert-manager or the mesh rotates
  certificates automatically.
- **No revocation** for the development certificates; a leaked development key is replaced by deleting
  `infra/tls/generated/` and running the script again.
- **One cached token per transfer-service instance.** Calls that find it expiring at the same moment may each request
  one; Keycloak sees a few extra requests, nothing fails.
- **Health and reflection need the token too.** Probes therefore use the HTTP readiness endpoint on the management
  port: docker compose's health checks do (ADR-0024), and so will a deployment's.
- **account-service needs the realm's keys.** It fetches them on first use and caches them; if Keycloak is down when
  a freshly started account-service gets its first call, that call answers `UNAVAILABLE` and is retried as above.

## Tests

- account-service `GrpcSecurityIT` (real TLS port, certificates issued in the test): service token over TLS reaches
  the service; no token, wrong audience, foreign signature and `system:` subject are `UNAUTHENTICATED`; a token
  without `LEDGER_POSTING` is `PERMISSION_DENIED`; a plaintext client and a client trusting another CA cannot connect.
  open-banking-service's `ACCOUNT_LOOKUP` token reaches both lookups and gets `PERMISSION_DENIED` from `PostTransfer`
  and `ReverseTransfer`; transfer-service's `LEDGER_POSTING` token still reaches posting and reversal.
  `GrpcExceptionTranslatorTest` covers the three security codes.
- `ServiceAccountTokenSupplierTest` (libs/security since 2026-12-10, ADR-0001): five calls share one token from one request, with the client's
  id and secret; the token is replaced inside the refresh window; an endpoint that errors, does not listen or never
  answers fails within the timeout as `UNAVAILABLE`; a failure is not cached.
- transfer-service `AccountServiceClientIT`, `AccountServiceTlsIT`, `PostingRecoveryJobIT`, `TransferFlowIT`: every
  call carries the token from one request; no token means nothing is sent, an unknown posting and a 503 lookup;
  refused tokens log an ERROR; TLS works with the trusted CA and fails with another; with Keycloak unreachable an
  approval answers 202 `APPROVED`, recovery counts attempts with its backoff, posts once Keycloak is back, and flags
  `RECOVERY_EXHAUSTED` after the last attempt.
- End-to-end: every transfer runs over TLS with a real Keycloak token and certificates from the repository's script.

## Amendments

- **2026-12-10: the role is checked per method; the lookups also accept `ACCOUNT_LOOKUP`.** open-banking-service
  (ADR-0026) must ask whose an account is and whether it is open before a customer authorises a consent, and nothing
  more. Giving it `LEDGER_POSTING` would let a consent service move money. Instead account-service's gRPC rules name the
  methods: `GetCustomerAccount` and `FindCustomerAccountByIban` need `LEDGER_POSTING` or `ACCOUNT_LOOKUP`;
  `PostTransfer`, `ReverseTransfer` and everything else, reflection and health included, still need `LEDGER_POSTING`.
  A method added later is posting-only until it is listed, so a new role never gains a method by accident.
  `ACCOUNT_LOOKUP` is held only by the service account of the realm's `open-banking-service` client, whose token names
  only `account-service` as its audience, like transfer-service's. open-banking-service gets its token from
  `libs/security` (ADR-0001) and sends it on its `account-service` channel alone, over the same TLS. transfer-service's
  calls are unchanged.
- **2026-12-10: account information reads need `ACCOUNT_LOOKUP` alone.** For third parties' account information
  (ADR-0026), account-service has a second gRPC service, `corebank.ledger.v1.AccountInformationService`, with
  `GetAccountBalance` and `ListAccountEntries`. Its rules name both methods with `ACCOUNT_LOOKUP` only: open-banking-service
  reads balances and ledger lines, and transfer-service, which posts but never reads for a customer's third party, is
  refused with PERMISSION_DENIED (`GrpcSecurityIT`). open-banking-service calls it on the same `account-service`
  channel and with the same token as its lookups.
- **2026-12-10: transfer-service serves a gRPC API too, for `PAYMENT_INITIATION` alone.** open-banking-service relays
  payments customers authorised (ADR-0026) to `corebank.transfers.v1.PaymentInitiationService` on transfer-service's
  port 9091. The same rules hold as for account-service's API: TLS only, with the certificate `transfer-service.crt`
  issued by the same development CA (`generate-dev-certs.sh` adds it and keeps an existing valid CA, so clients trust
  it at once; compose's `certs-init` copies it into a volume only transfer-service mounts), and a token that
  transfer-service's HTTP API would accept too. The rules name `InitiatePayment` and `GetPaymentTransfer` with
  `PAYMENT_INITIATION`, held only by open-banking-service's service account; every other call, health and reflection
  included, is refused (`denyAll`), so a method added later stays closed until it is listed. The caller is named by
  the token's `azp`, and a token without it is UNAUTHENTICATED. The statuses carry `google.rpc.ErrorInfo` with the
  domain `transfer-service`; the translation of token failures is shared with account-service in `libs/security`
  (`GrpcErrors`). Tested by `PaymentInitiationGrpcIT` (real TLS port: the relay's token passes; no token, a token for
  another audience, a foreign signature or no `azp` are UNAUTHENTICATED; `ACCOUNT_LOOKUP`, `LEDGER_POSTING` and a
  customer's token are PERMISSION_DENIED; a plaintext client cannot connect).

## Amendment: open-banking-service's token for transfer-service (2026-12-13)

open-banking-service's service account token now names two audiences, `account-service` and `transfer-service`,
and carries `ACCOUNT_LOOKUP` and `PAYMENT_INITIATION`. One token serves both channels: each server checks that it is
named as an audience and lets each role reach only its methods, so the token reaches account-service's lookups and
transfer-service's two payment methods and nothing else; it is attached only to these two channels. Separate clients
per audience were not worth a second secret for one service. `RealmExportE2EIT` checks the audiences.

