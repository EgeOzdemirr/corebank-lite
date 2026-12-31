# Demo: ten steps through the system

A walk through the system after [Run it](../README.md#run-it), about ten minutes, with synthetic data only.

## 1. Load the demo data

One command opens three accounts and makes four transfers through the gateway, as a client
would ([scripts/demo-data.sh](../scripts/demo-data.sh)); it runs in a container of its own, so the host needs no tools:

```bash
docker compose --profile demo run --rm demo-data
```

It prints each account and transfer with its id and status: `accountadmin1` opens two accounts for `customer1`
(Zeynep Arslan) and one for `customer2` (Mehmet Demir); `customer1` sends 1250.00 and 750.00 TRY to Mehmet, both below
the approval threshold of 50000.00 TRY and therefore `POSTED` at once, and 60000.00 TRY to her own savings account,
which waits for a checker (`PENDING_APPROVAL`); Mehmet sends 300.00 TRY back (`POSTED`). Every request carries a
correlation id starting with the run's `demo-<time>` prefix, printed first. Each run opens new accounts, so running it
again adds another set.

## 2. Approve the large transfer (maker-checker)

Open the panel at <http://localhost:4200> and sign in as `checker1`
with the demo password. **Approvals** lists the 60000.00 transfer; approve it, confirm, and it is `POSTED`. Every look
of staff at transfers is recorded in the audit trail with a reason (ADR-0037); on this page it is always a transaction
review. The maker can never approve their own transfer, and a customer cannot sign in to the panel at all.

## 3. Reverse a transfer (maker-checker again, ADR-0016)

Sign out, sign in as `reverser1`, open **Transfers**, choose
a reason for looking at them, filter by `POSTED`, and request the reversal of the 750.00 transfer with the reason
`DUPLICATE_TRANSFER`. Sign in as `checker2`: **Reversals** asks for a reason too and shows the pending request; approve
it. The reversal is `POSTED` and the transfer `REVERSED`: a new posting moves the money back, and the ledger keeps both
(ADR-0002).

## 4. See the balances

As `accountadmin1`, open **Accounts** and choose a reason, which is recorded in the audit trail
with every page you open (ADR-0037). It shows every account with its balance, Zeynep's and Mehmet's after the four
transfers and the reversal.

## 5. Check the audit trail (ADR-0010, ADR-0011, ADR-0021)

As `auditor1`, open **Audit trail** and choose a
reason, which is recorded in the trail with every page you read. It lists every event of the steps above, newest first,
IBANs cut to their last four digits and names to initials. Filter by a correlation id the
script printed (for example `demo-<time>-duplicate`) to see one transfer's events, then **Verify the chain**:
`VALID`, with the number of records checked.

## 6. Follow a transfer in Jaeger (ADR-0019)

At <http://localhost:16686>, search service `gateway` for
`POST /api/v1/transfers`: one trace runs from the gateway through transfer-service and the gRPC posting in
account-service, then through the outbox and Kafka to audit-service and notification-service.

## 7. Look at Grafana (ADR-0018)

At <http://localhost:3000> (user `admin`, `GRAFANA_ADMIN_PASSWORD`), the dashboard
"corebank-lite overview" shows the traffic of the steps above, latency, the outbox, the review queues and the firing
alerts. "corebank-lite monitoring and controls" shows AML alerts and cases, the latest result of every IT control and
the state of the audit trail. Prometheus at <http://localhost:9095> lists the alert rules.

## 8. Run the reconciliation (ADR-0023)

It compares every balance with the ledger at 02:00. To see a run now, let it
run every five minutes and recreate account-service:

```bash
grep -q "^RECONCILIATION_CRON=." .env || echo "RECONCILIATION_CRON=0 */5 * * * *" >> .env
docker compose up -d --wait account-service
```

Within five minutes Grafana shows the latest run as balanced, and so does the API (with the `token` helper of
Identity in [inside-the-setup.md](inside-the-setup.md), and `COREBANK_DEMO_USER_PASSWORD` exported from
`.env`):

```bash
curl -s -H "Authorization: Bearer $(token auditor1)" localhost:8083/ops/reconciliation-runs | jq '.runs[0]'
```

Delete the `RECONCILIATION_CRON` line from `.env` and recreate account-service to go back to the nightly run.

## 9. Work a money laundering case (ADR-0028, ADR-0032)

A second command makes transfers that transaction monitoring
notices ([scripts/demo-alerts.sh](../scripts/demo-alerts.sh)), waits for the alerts and prints them:

```bash
docker compose --profile demo run --rm demo-alerts
```

Zeynep sends 46500.00, 48000.00 and 49000.00 TRY from a new account, each just below the approval threshold: one alert
for structuring (R01), and one for each large transfer from a new account (R04). Mehmet sends 40000.00 TRY from an
account opened moments ago (R04). Another account is opened in a name from the synthetic EU sanctions list and gets a
payment from Mehmet: two alerts on the same listed entry (R05). Each run opens new accounts and adds another set.

In the panel, sign in as `amlanalyst1` with the AML staff's password (`COREBANK_AML_USER_PASSWORD`). **Alerts** lists the
queue once you have chosen why you look at it, which is recorded in the audit trail with every alert and case you open;
your own open case needs no reason (ADR-0038). Open an R05 alert and then a case from it: the other alert on the entry comes along. Take the case on and propose
its closure with a reason and a note. Sign in as `amlsupervisor1`: **Cases** opens with the closures that wait; open the
parties for a reason if you need them, then approve or send back. A case about Zeynep's R01 alert cannot be closed while
her R04 alerts are undecided: add them to the case or dismiss them.

A closed case has an evidence pack (ADR-0034): **Download the evidence pack** on its page saves it. This command checks
the downloaded file against the digest in the audit trail, which it reads as `auditor1`:

```bash
COREBANK_DEMO_USER_PASSWORD=$(grep '^COREBANK_DEMO_USER_PASSWORD=' .env | cut -d= -f2-) \
  scripts/verify-evidence-pack.sh ~/Downloads/case-<case id>.zip
```

The reasons people wrote down and the names and IBANs are in the pack encrypted, in two files with a key each. A key is
destroyed when its retention period ends; the pack can be checked before and after. `--open notes` asks for the notes'
key as `auditor1`, on record, and prints them:

```bash
COREBANK_DEMO_USER_PASSWORD=$(grep '^COREBANK_DEMO_USER_PASSWORD=' .env | cut -d= -f2-) \
  scripts/verify-evidence-pack.sh --open notes ~/Downloads/case-<case id>.zip
```

Names and IBANs are never opened for auditors. `--open parties` asks for their key as `amlsupervisor1`:

```bash
COREBANK_DEMO_USER_PASSWORD=$(grep '^COREBANK_DEMO_USER_PASSWORD=' .env | cut -d= -f2-) \
  COREBANK_AML_USER_PASSWORD=$(grep '^COREBANK_AML_USER_PASSWORD=' .env | cut -d= -f2-) \
  scripts/verify-evidence-pack.sh --open parties ~/Downloads/case-<case id>.zip
```

## 10. Let the IT general controls find accounts that break the rules (ADR-0033)

The first command adds four synthetic
accounts to Keycloak: one with conflicting roles, one of an employee who left, one nobody owns and one nobody uses. The
restart starts the controls after a minute instead of at the next six-hour run; then `check` looks for every finding in
[scripts/itgc-violations.json](../scripts/itgc-violations.json):

```bash
docker compose --profile demo run --rm itgc-violations seed
docker compose restart itgc-controls
sleep 90
docker compose --profile demo run --rm itgc-violations check
```

The unused account shows `no answer ... OBSERVED_TOO_SHORT` until this Keycloak has recorded logins for 60 days: before
that nobody can know who is unused, and the control says so instead of calling itself clean. `itgc-violations remove`
deletes the four accounts; the next run marks their findings as resolved.

The controls have an evidence pack too, for the whole audit period: every run and finding, how regularly each control
ran, and the access reviews. Whom they are about is encrypted in it, and only auditors are given the key. As `auditor1`,
this has a pack made, saves it, checks it against the audit trail and prints the encrypted part:

```bash
bash <<'EOF'
export COREBANK_DEMO_USER_PASSWORD=$(grep '^COREBANK_DEMO_USER_PASSWORD=' .env | cut -d= -f2-)
source scripts/demo-client.sh
pack=$(post "$(token auditor1)" /api/v1/itgc/evidence-packs evidence-pack "" | jq --raw-output .id)
curl --fail --silent --header "Authorization: Bearer $(token auditor1)" --output ~/Downloads/itgc-$pack.zip \
  "$GATEWAY_URL/api/v1/itgc/evidence-packs/$pack"
sleep 5
scripts/verify-evidence-pack.sh --open people ~/Downloads/itgc-$pack.zip
EOF
```
