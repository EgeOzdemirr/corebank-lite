#!/usr/bin/env bash
# Starts the whole system with docker compose and checks it the way a client and an attacker on the host would see it
# (ADR-0015, ADR-0024): everything healthy, a request with a token through the gateway, none without one, no service
# port published, no service reachable from the edge network, and the panel's settings served. Then it recreates the
# gateway, account-service and Redis at new addresses and checks that the panel, the gateway, transfer-service's gRPC
# channel and its Redis client find them again, replaces Kafka's container and checks that nothing it held is lost
# (kafka-continuity.sh), and loads the demo data and alerts (README, Demo), closes a case, checks its evidence pack
# (ADR-0034), that every query of the monitoring and controls dashboard has an answer (ADR-0018) and that no transaction
# hangs in Kafka (ADR-0028). Needs a complete .env and curl, jq and unzip on the host; it leaves the containers running with two accounts and a few
# transfers of its own and the demo's (CI removes everything with docker compose down -v). On Docker Engine for Linux,
# holding an old address needs configured subnets: add compose.ci.yml, as CI does (Docker Desktop needs nothing).
#
# Usage: compose-smoke.sh [--with-env]; the option goes to update-stack.sh, which starts or updates the system.
set -euo pipefail
cd "$(dirname "$0")/.."

readonly WAIT_SECONDS=600
readonly REALM_PATH=/realms/corebank/protocol/openid-connect/token
readonly CHECK_TIMEOUT_SECONDS=5
# Longer than the gateway's and the panel's DNS caches (5 s), far shorter than Docker's DNS TTL (10 minutes).
readonly NEW_ADDRESS_WAIT_SECONDS=20
# What docker reports for a container it killed because it had not stopped in time (128 + SIGKILL).
readonly KILLED_EXIT_CODE=137
# Longer than the minute after which kafka-transactions.sh may call an open transaction hanging.
readonly HANGING_AFTER_SECONDS=75
readonly PLACEHOLDER_IMAGE=busybox:1.37
readonly PLACEHOLDER_LABEL=corebank.compose-smoke.placeholder
# Every port a service listens on: HTTP, gRPC and management. None may be published (ADR-0015, ADR-0018).
readonly UNPUBLISHED_PORTS=(
  account-service:8080 account-service:9090 account-service:8090
  transfer-service:8081 transfer-service:8091
  audit-service:8082 audit-service:8092
  notification-service:8094
  open-banking-service:8084 open-banking-service:8095
  aml-monitor:8085 aml-monitor:8096
  itgc-controls:8086 itgc-controls:8097
  gateway:8093
)

# The last value .env gives a name (a later line overrides an earlier one, as docker compose reads it), or a default.
env_value() {
  local value
  value=$(grep "^$1=" .env | tail -n 1 | cut -d= -f2- || true)
  echo "${value:-$2}"
}

fail() {
  echo "FAILED: $*" >&2
  exit 1
}

passed() {
  echo "ok: $*"
}

http_status() {
  curl --silent --output /dev/null --max-time "$CHECK_TIMEOUT_SECONDS" --write-out '%{http_code}' "$@"
}

[[ -f .env ]] || fail ".env is missing; copy .env.example and fill it in (README, Run it)"
gateway_url="http://localhost:$(env_value GATEWAY_PORT 8083)"
keycloak_url="http://localhost:$(env_value KEYCLOAK_HOST_PORT 8180)"
panel_url="http://localhost:$(env_value PANEL_HOST_PORT 4200)"
readonly gateway_url keycloak_url panel_url
# Evidence packs name the commit the images are built from (ADR-0034).
COREBANK_REVISION=$(git describe --always --dirty --abbrev=40 --exclude='*')
export COREBANK_REVISION

# Every container of a service built from this tree, with the image it runs and the one its tag names now, one per line.
built_containers() {
  local service image container
  docker compose config --format json \
    | jq --raw-output '.services | to_entries[] | select(.value.build) | "\(.key) \(.value.image)"' \
    | while read -r service image; do
        for container in $(docker compose ps --all --quiet "$service"); do
          echo "$service $(docker inspect --format '{{.Image}}' "$container")" \
            "$(docker image inspect --format '{{.Id}}' "$image")"
        done
      done
}

# README's update, right for a first start too.
scripts/update-stack.sh "$@"
passed "every service is running and healthy"

# A container left running on an earlier image runs old code although the build succeeded (an update after "git pull").
images=$(built_containers)
stale=$(awk '$2 != $3 { print $1 }' <<< "$images")
[[ -z "$stale" ]] || echo "service, image of its container, image of its tag:"$'\n'"$images" >&2
[[ -z "$stale" ]] || fail "these containers still run an earlier image: ${stale//$'\n'/ }"
passed "every container runs the image built from this tree"

# Every service's database belongs to the service's own role, and so does everything in it; no other role may connect
# to it, nor to PostgreSQL's own databases (ADR-0029). On an updated stack this checks the move from the shared user.
readonly DATABASE_SERVICES=(ACCOUNT TRANSFER AUDIT NOTIFICATION OPEN_BANKING AML ITGC)
admin_sql() { # admin_sql <database> <query>: the result, as the administrator over the container's own socket
  docker compose exec -T postgres sh -c \
    'psql --no-psqlrc --tuples-only --no-align -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$1" -c "$2"' sh "$1" "$2"
}
for service in "${DATABASE_SERVICES[@]}"; do
  database=$(env_value "${service}_DB_NAME" '')
  role=$(env_value "${service}_DB_USERNAME" '')
  owner=$(admin_sql "$database" "SELECT pg_get_userbyid(datdba) FROM pg_database WHERE datname = current_database()")
  [[ "$owner" == "$role" ]] || fail "$database belongs to $owner, not to its service's role $role (ADR-0029)"
  others=$(admin_sql "$database" "SELECT count(*) FROM (
      SELECT c.relowner AS owner FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
       WHERE n.nspname = 'public'
      UNION ALL
      SELECT p.proowner FROM pg_proc p JOIN pg_namespace n ON n.oid = p.pronamespace WHERE n.nspname = 'public'
      UNION ALL
      SELECT nspowner FROM pg_namespace WHERE nspname = 'public') objects
    WHERE owner <> (SELECT datdba FROM pg_database WHERE datname = current_database())")
  [[ "$others" == 0 ]] || fail "$others objects in $database belong to another role than $role"
done
# template0 accepts no connection at all (datallowconn), whatever its rights say.
open_to_everyone=$(admin_sql postgres "SELECT string_agg(datname, ' ') FROM pg_database
  WHERE datallowconn AND has_database_privilege('public', datname, 'CONNECT')")
[[ -z "$open_to_everyone" ]] || fail "every role may connect to: $open_to_everyone (ADR-0029)"
# A role's own password over TCP, as the services log in; the password goes to psql through the environment only.
if PGPASSWORD=$(env_value TRANSFER_DB_PASSWORD '') docker compose exec -T -e PGPASSWORD postgres \
    psql --no-psqlrc -h 127.0.0.1 -U "$(env_value TRANSFER_DB_USERNAME '')" -d "$(env_value ACCOUNT_DB_NAME '')" \
    -c 'SELECT 1' > /dev/null 2>&1; then
  fail "transfer-service's role connects to account-service's database (ADR-0029)"
fi
passed "every database belongs to its service's role alone, and no other role connects to it"

token=$(curl --silent --fail --max-time "$CHECK_TIMEOUT_SECONDS" \
  --data client_id=corebank-cli --data grant_type=password --data username=accountadmin1 \
  --data-urlencode "password=$(env_value COREBANK_DEMO_USER_PASSWORD '')" \
  "$keycloak_url$REALM_PATH" | jq --raw-output .access_token)
[[ -n "$token" && "$token" != null ]] || fail "no token from Keycloak at $keycloak_url"

# accountadmin1 sees other people's accounts, so a list needs a reason (ADR-0037).
readonly ACCOUNT_LIST_PATH="/api/v1/accounts?reason=INVESTIGATION"
status=$(http_status --header "Authorization: Bearer $token" "$gateway_url$ACCOUNT_LIST_PATH")
[[ "$status" == 200 ]] || fail "GET /api/v1/accounts through the gateway with a token answered $status, not 200"
passed "the gateway serves a request with a token"

status=$(http_status "$gateway_url/api/v1/accounts")
[[ "$status" == 401 ]] || fail "GET /api/v1/accounts through the gateway without a token answered $status, not 401"
passed "the gateway refuses a request without a token"

# The AML staff log in with their own password, and the gateway routes the AML API to aml-monitor (ADR-0028), which
# accepts their token: a customer without alerts, here one that does not exist, has no risk score.
readonly NO_CUSTOMER=c1000000-0000-4000-8000-00000000ffff
aml_token=$(curl --silent --fail --max-time "$CHECK_TIMEOUT_SECONDS" \
  --data client_id=corebank-cli --data grant_type=password --data username=amlanalyst1 \
  --data-urlencode "password=$(env_value COREBANK_AML_USER_PASSWORD '')" \
  "$keycloak_url$REALM_PATH" | jq --raw-output .access_token)
[[ -n "$aml_token" && "$aml_token" != null ]] || fail "no token for amlanalyst1 from Keycloak at $keycloak_url"
status=$(http_status --header "Authorization: Bearer $aml_token" \
  "$gateway_url/api/v1/aml/customers/$NO_CUSTOMER/risk-score?reason=INVESTIGATION")
[[ "$status" == 404 ]] || fail "GET a risk score through the gateway as amlanalyst1 answered $status, not 404"
status=$(http_status --header "Authorization: Bearer $token" \
  "$gateway_url/api/v1/aml/customers/$NO_CUSTOMER/risk-score?reason=INVESTIGATION")
[[ "$status" == 403 ]] || fail "GET a risk score through the gateway as accountadmin1 answered $status, not 403"
passed "the gateway routes the AML API to aml-monitor, which serves AML staff only"

# The control reviewer logs in with a password of their own, and the gateway routes the ITGC API to itgc-controls
# (ADR-0033), which has registered its segregation of duties matrix in its own database.
itgc_token=$(curl --silent --fail --max-time "$CHECK_TIMEOUT_SECONDS" \
  --data client_id=corebank-cli --data grant_type=password --data username=itgcreviewer1 \
  --data-urlencode "password=$(env_value COREBANK_ITGC_USER_PASSWORD '')" \
  "$keycloak_url$REALM_PATH" | jq --raw-output .access_token)
[[ -n "$itgc_token" && "$itgc_token" != null ]] || fail "no token for itgcreviewer1 from Keycloak at $keycloak_url"
status=$(http_status --header "Authorization: Bearer $itgc_token" "$gateway_url/api/v1/itgc/sod-matrix")
[[ "$status" == 200 ]] || fail "GET the SoD matrix through the gateway as itgcreviewer1 answered $status, not 200"
status=$(http_status --header "Authorization: Bearer $token" "$gateway_url/api/v1/itgc/sod-matrix")
[[ "$status" == 403 ]] || fail "GET the SoD matrix through the gateway as accountadmin1 answered $status, not 403"
passed "the gateway routes the ITGC API to itgc-controls, which serves the reviewer"

# docker compose port fails for a port that is not published; some versions print ":0" instead.
for service_port in "${UNPUBLISHED_PORTS[@]}"; do
  published=$(docker compose port "${service_port%%:*}" "${service_port##*:}" 2>/dev/null || true)
  if [[ -n "$published" && "$published" != ":0" ]]; then
    fail "$service_port is published at $published"
  fi
done
passed "no service port is published"

# Whether the panel's container gets any HTTP answer from the address, whatever its status: the panel is on the edge
# network only, so it reaches the gateway and never a service behind it.
panel_reaches() {
  local response
  response=$(docker compose exec -T panel wget --server-response --spider --timeout "$CHECK_TIMEOUT_SECONDS" "$1" \
    2>&1 || true)
  grep --quiet 'HTTP/' <<<"$response"
}

panel_reaches http://gateway:8083/ || fail "the panel's container gets no answer from the gateway"
for service_address in account-service:8080 transfer-service:8081 audit-service:8082 itgc-controls:8086; do
  if panel_reaches "http://$service_address/"; then
    fail "the panel's container reaches $service_address directly"
  fi
done
passed "the edge network reaches the gateway, not the services"

status=$(http_status "$panel_url/config.json")
[[ "$status" == 200 ]] || fail "the panel's /config.json answered $status, not 200"
passed "the panel serves its settings"

remove_placeholders() {
  local placeholder
  for placeholder in $(docker ps --quiet --filter "label=$PLACEHOLDER_LABEL"); do
    docker rm --force "$placeholder" > /dev/null
  done
}
trap remove_placeholders EXIT

# Recreates a service's container at new addresses, as when other containers have taken its old ones meanwhile:
# placeholders hold every old address while the service starts again.
recreate_at_new_addresses() {
  local service=$1 container network address network_address
  local -a old_addresses=()
  container=$(docker compose ps --quiet "$service")
  # A read loop rather than mapfile: macOS still ships bash 3.2.
  while read -r network_address; do
    [[ -n "$network_address" ]] && old_addresses+=("$network_address")
  done < <(docker inspect --format \
    '{{range $name, $settings := .NetworkSettings.Networks}}{{$name}} {{$settings.IPAddress}}{{println}}{{end}}' \
    "$container")
  docker compose rm --stop --force "$service" > /dev/null 2>&1
  for network_address in "${old_addresses[@]}"; do
    read -r network address <<<"$network_address"
    docker run --detach --rm --label "$PLACEHOLDER_LABEL" --network "$network" --ip "$address" \
      "$PLACEHOLDER_IMAGE" sleep 600 > /dev/null
  done
  docker compose up --detach --no-deps --wait --wait-timeout "$WAIT_SECONDS" "$service" > /dev/null 2>&1
  [[ "$(docker compose ps --quiet "$service")" != "$container" ]] || fail "$service was not recreated"
}

# Retries a check until it passes or the wait is over: a cached address may be up to 5 seconds old.
eventually() {
  local description=$1 deadline=$((SECONDS + NEW_ADDRESS_WAIT_SECONDS))
  shift
  until "$@"; do
    ((SECONDS < deadline)) || fail "$description within $NEW_ADDRESS_WAIT_SECONDS s"
    sleep 1
  done
}

answers_200() {
  [[ "$(http_status --header "Authorization: Bearer $token" "$1")" == 200 ]]
}

recreate_at_new_addresses gateway
eventually "the panel did not reach the recreated gateway" answers_200 "$panel_url$ACCOUNT_LIST_PATH"
passed "the panel reaches the gateway at its new address"

recreate_at_new_addresses account-service
eventually "the gateway did not reach the recreated account-service" answers_200 "$gateway_url$ACCOUNT_LIST_PATH"
passed "the gateway reaches account-service at its new address"

open_account() { # open_account <customer id> <holder name> <TCKN>: prints the new account as JSON
  curl --silent --fail --max-time "$CHECK_TIMEOUT_SECONDS" --header "Authorization: Bearer $token" \
    --header 'Content-Type: application/json' --data "$(jq --null-input --compact-output \
      --arg customer "$1" --arg holder "$2" --arg tckn "$3" \
      '{customerId: $customer, holderName: $holder, holderTckn: $tckn, currency: "TRY", openingDeposit: "1000.00"}')" \
    "$gateway_url/api/v1/accounts"
}
source_account=$(open_account c1000000-0000-4000-8000-000000000001 "Zeynep Arslan" 10000000146)
target_account=$(open_account c1000000-0000-4000-8000-000000000002 "Mehmet Demir" 10000000078)
customer_token=$(curl --silent --fail --max-time "$CHECK_TIMEOUT_SECONDS" \
  --data client_id=corebank-cli --data grant_type=password --data username=customer1 \
  --data-urlencode "password=$(env_value COREBANK_DEMO_USER_PASSWORD '')" \
  "$keycloak_url$REALM_PATH" | jq --raw-output .access_token)
transfers_sent=0
# Below the approval threshold, so transfer-service posts it at once over gRPC (ADR-0004, ADR-0005). Each one has an
# idempotency key of its own, which transfer-service keeps in Redis (ADR-0006). Prints the transfer's status.
post_transfer() {
  transfers_sent=$((transfers_sent + 1))
  curl --silent --max-time "$CHECK_TIMEOUT_SECONDS" --header "Authorization: Bearer $customer_token" \
    --header "Idempotency-Key: compose-smoke-$(date +%s)-$transfers_sent" --header 'Content-Type: application/json' \
    --data "$(jq --null-input --compact-output --arg source "$(jq --raw-output .accountId <<<"$source_account")" \
      --arg target "$(jq --raw-output .iban <<<"$target_account")" \
      '{sourceAccountId: $source, targetIban: $target, beneficiaryName: "Mehmet Demir",
        amount: {amount: "10.00", currency: "TRY"}, channel: "INTERNET_BANKING"}')" \
    "$gateway_url/api/v1/transfers" | jq --raw-output .status
}
transfer_status=$(post_transfer)
[[ "$transfer_status" == POSTED ]] \
  || fail "a transfer after account-service was recreated ended $transfer_status, not POSTED (gRPC channel)"
passed "transfer-service posts to account-service at its new address over gRPC"

transfer_is_posted() {
  [[ "$(post_transfer)" == POSTED ]]
}
recreate_at_new_addresses redis
eventually "transfer-service did not reach the recreated Redis (idempotency store)" transfer_is_posted
passed "transfer-service reaches Redis at its new address"

# Kafka's data outlives its container (ADR-0025): new containers of Kafka and aml-monitor find every event, offset and
# dead letter, detection's state and the whitelist (kafka-continuity.sh). aml-monitor stops first: a broker that stops
# while detection runs can leave a transaction open for good (ADR-0028). Exit code 137 means docker killed one that
# needed longer than its grace period.
kafka_state=$(mktemp -d)
kafka_continuity() { # kafka_continuity <prepare, kept or emptied>
  COREBANK_DEMO_USER_PASSWORD=$(env_value COREBANK_DEMO_USER_PASSWORD '') \
    COREBANK_AML_USER_PASSWORD=$(env_value COREBANK_AML_USER_PASSWORD '') GATEWAY_URL=$gateway_url \
    KEYCLOAK_URL=$keycloak_url scripts/kafka-continuity.sh "$1" "$kafka_state" 2> "$kafka_state/log" \
    || fail "kafka-continuity.sh $1: $(cat "$kafka_state/log")"
}
kafka_continuity prepare
kafka_before=$(docker compose ps --all --quiet kafka)
docker compose stop aml-monitor kafka > /dev/null 2>&1
kafka_stopped_at=$SECONDS
for service in aml-monitor kafka; do
  exit_code=$(docker inspect --format '{{.State.ExitCode}}' "$(docker compose ps --all --quiet "$service")")
  [[ "$exit_code" != "$KILLED_EXIT_CODE" ]] || fail "$service was killed before it had stopped (stop_grace_period)"
done
for service in kafka aml-monitor; do
  output=$(docker compose up --detach --no-deps --force-recreate --wait --wait-timeout "$WAIT_SECONDS" "$service" 2>&1) \
    || fail "$service did not start again: $output"
done
[[ "$(docker compose ps --all --quiet kafka)" != "$kafka_before" ]] || fail "Kafka's container was not replaced"
kafka_continuity kept
rm -r "$kafka_state"
passed "a new Kafka container keeps everything the old one held, and nothing was killed while it stopped"

# The demo container is a client on the edge network; the script checks the status of every transfer it makes.
docker compose --profile demo run --rm demo-data >/dev/null || fail "the demo data did not load (README, Demo)"
passed "the demo data loads through the gateway"

# It waits until every alert it means to raise is in the queue, as an analyst sees it (ADR-0028).
docker compose --profile demo run --rm demo-alerts >/dev/null || fail "the demo alerts were not raised (README, Demo)"
passed "the demo transfers raise their alerts"

# End-to-end tests prove that the controls find these accounts; here only that the command works (ADR-0033).
for step in seed remove; do
  docker compose --profile demo run --rm itgc-violations "$step" >/dev/null \
    || fail "itgc-violations $step did not work (README, Demo)"
done
passed "the accounts that break the access rules on purpose can be added and removed"

# aml <token> <GET or POST> <path below /api/v1/aml> [<JSON body>]: the answer's body
aml() {
  local body=()
  [[ -z "${4:-}" ]] || body=(--header 'Content-Type: application/json' --data "$4")
  curl --silent --show-error --fail --max-time "$CHECK_TIMEOUT_SECONDS" --request "$2" \
    --header "Authorization: Bearer $1" ${body[@]+"${body[@]}"} "$gateway_url/api/v1/aml$3" \
    || fail "$2 /api/v1/aml$3 through the gateway failed"
}

staff_token() { # staff_token <login> <name of the password in .env>
  curl --silent --fail --max-time "$CHECK_TIMEOUT_SECONDS" \
    --data client_id=corebank-cli --data grant_type=password --data "username=$1" \
    --data-urlencode "password=$(env_value "$2" '')" "$keycloak_url$REALM_PATH" \
    | jq --exit-status --raw-output .access_token || fail "no token for $1 from Keycloak at $keycloak_url"
}

# A case from its alert to a second person's approval, whose evidence pack matches the digest in the audit trail
# (ADR-0034). An auditor downloads it, and the script reads the digest from the trail itself.
analyst_token=$(staff_token amlanalyst1 COREBANK_AML_USER_PASSWORD)
supervisor_token=$(staff_token amlsupervisor1 COREBANK_AML_USER_PASSWORD)
auditor_token=$(staff_token auditor1 COREBANK_DEMO_USER_PASSWORD)
alert_id=$(aml "$analyst_token" GET "/alerts?status=NEW&size=100&reason=CASEWORK" \
  | jq --raw-output '[.items[] | select(.ruleId == "R05")][0].alertId')
case_id=$(aml "$analyst_token" POST /cases "{\"alertId\":\"$alert_id\"}" | jq --raw-output .caseId)
aml "$analyst_token" POST "/cases/$case_id/assignment" > /dev/null
# Other alerts on the same customer would hold the closure up. One by one, asking again each time: an alert brings the
# repeats of its match into the case with it (ADR-0032). The case is the analyst's own, so nobody asks why (ADR-0038).
next_undecided() {
  aml "$analyst_token" GET "/cases/$case_id/undecided-alerts?size=1" | jq --raw-output '.items[0].alertId // empty'
}
while undecided_id=$(next_undecided) && [[ -n "$undecided_id" ]]; do
  aml "$analyst_token" POST "/cases/$case_id/alerts" "{\"alertId\":\"$undecided_id\"}" > /dev/null
done
readonly closure_note="The name is the one on the synthetic list."
version=$(aml "$analyst_token" POST "/cases/$case_id/closure-proposal" \
  "{\"outcome\":\"STR_DRAFTED\",\"reasonCode\":\"LISTED_PARTY\",\"note\":\"$closure_note\"}" \
  | jq --raw-output .version)
aml "$supervisor_token" POST "/cases/$case_id/closure-approval" "{\"version\":$version}" > /dev/null
evidence_directory=$(mktemp -d)
aml "$auditor_token" GET "/cases/$case_id/evidence-pack?reason=AUDIT_SAMPLING" > "$evidence_directory/pack.zip"
[[ "$(unzip -p "$evidence_directory/pack.zip" manifest.json | jq --raw-output .applicationRevision)" \
  == "$COREBANK_REVISION" ]] || fail "the evidence pack does not name the commit $COREBANK_REVISION"
verify_pack() { # verify_pack [--open notes|parties|people]
  COREBANK_DEMO_USER_PASSWORD=$(env_value COREBANK_DEMO_USER_PASSWORD '') \
    COREBANK_AML_USER_PASSWORD=$(env_value COREBANK_AML_USER_PASSWORD '') GATEWAY_URL=$gateway_url \
    KEYCLOAK_URL=$keycloak_url scripts/verify-evidence-pack.sh "$@" "$evidence_directory/pack.zip" 2>&1
}
# The outbox and the audit consumer need a moment.
deadline=$((SECONDS + NEW_ADDRESS_WAIT_SECONDS))
until verified=$(verify_pack); do
  ((SECONDS < deadline)) || fail "the evidence pack of case $case_id does not match the audit trail: $verified"
  sleep 2
done
passed "a closed case's evidence pack matches the digest in the audit trail"
opened=$(verify_pack --open notes) || fail "the notes in the evidence pack do not open for the auditor: $opened"
[[ "$opened" == *"$closure_note"* && "$opened" != *beneficiaryName* ]] \
  || fail "the notes in the evidence pack are not the reason of the closure alone"
opened=$(verify_pack --open parties) || fail "the parties in the evidence pack do not open for a supervisor: $opened"
[[ "$opened" == *'"beneficiaryName": "'* && "$opened" != *"$closure_note"* ]] \
  || fail "the parties in the evidence pack are not the parties alone"
passed "the auditor opens the notes in the evidence pack, a supervisor the parties"

# The same script and rules for the evidence pack of the IT general controls' audit period.
readonly ITGC_PACKS="$gateway_url/api/v1/itgc/evidence-packs"
pack_id=$(curl --silent --fail --max-time "$CHECK_TIMEOUT_SECONDS" --request POST \
  --header "Authorization: Bearer $auditor_token" "$ITGC_PACKS" | jq --raw-output .id) \
  || fail "itgc-controls made no evidence pack for the auditor"
curl --silent --fail --max-time "$CHECK_TIMEOUT_SECONDS" --header "Authorization: Bearer $auditor_token" \
  --output "$evidence_directory/pack.zip" "$ITGC_PACKS/$pack_id" || fail "evidence pack $pack_id cannot be read"
deadline=$((SECONDS + NEW_ADDRESS_WAIT_SECONDS))
until opened=$(verify_pack --open people); do
  ((SECONDS < deadline)) || fail "the evidence pack of the audit period does not match the audit trail: $opened"
  sleep 2
done
[[ "$opened" == *"$pack_id"* && "$opened" == *'"accessReviews"'* ]] \
  || fail "the encrypted file of the audit period's evidence pack is not the one about people"
passed "the audit period's evidence pack matches the audit trail and opens for the auditor"

# The dashboard of transaction monitoring and the controls, against the metrics of the services as they run here.
queries=$(scripts/check-dashboard-queries.sh infra/grafana/dashboards/corebank-p4.json \
  "http://localhost:$(env_value PROMETHEUS_HOST_PORT 9095)" 2>&1) || fail "$queries"
passed "$queries"

# No transaction may hang (ADR-0028): detection would wait for it for ever after its next start, and raise nothing. The
# tool only lists one whose last record is older than a minute, so this waits until Kafka's stop above is.
hanging_wait=$((kafka_stopped_at + HANGING_AFTER_SECONDS - SECONDS))
((hanging_wait <= 0)) || sleep "$hanging_wait"
transactions=$(docker compose exec -T kafka /opt/kafka/bin/kafka-transactions.sh --bootstrap-server kafka:19093 \
  --command-config /tmp/kafka/admin.properties find-hanging --broker-id 1 --max-transaction-timeout 1) \
  || fail "Kafka did not list its hanging transactions"
[[ "$transactions" == Topic* ]] || fail "unexpected list of hanging transactions: $transactions"
hanging=$(tail -n +2 <<< "$transactions" | sed '/^[[:space:]]*$/d')
[[ -z "$hanging" ]] || fail "transactions hang in Kafka (topic, partition, ...): $hanging"
passed "no transaction hangs in Kafka"
