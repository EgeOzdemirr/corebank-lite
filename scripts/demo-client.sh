#!/usr/bin/env bash
# What the demo scripts share (demo-data.sh, demo-alerts.sh), and kafka-continuity.sh with them: the synthetic
# customers, and a client of the gateway that asks for tokens, opens accounts, makes transfers and reads the alert
# queue. Sourced, never run on its own. The script that sources it sets run_id, the prefix of its correlation ids and
# idempotency keys, and admin_token before it opens an account.
#
# Prints identifiers and statuses only; never an IBAN or a TCKN (CLAUDE.md, forbidden patterns).
#
# Half of the names here are used, or set, by the script that sources this one.
# shellcheck disable=SC2034,SC2154

readonly GATEWAY_URL="${GATEWAY_URL:-http://localhost:8083}"
readonly KEYCLOAK_URL="${KEYCLOAK_URL:-http://localhost:8180}"
readonly TOKEN_PATH=/realms/corebank/protocol/openid-connect/token
readonly REQUEST_TIMEOUT_SECONDS=10
readonly ALERT_PAGE_SIZE=100
readonly CUSTOMER_ONE=c1000000-0000-4000-8000-000000000001
readonly CUSTOMER_TWO=c1000000-0000-4000-8000-000000000002
# Algorithm-valid synthetic TCKNs (CLAUDE.md: synthetic data only).
readonly ZEYNEP_TCKN=10000000146
readonly MEHMET_TCKN=10000000078

fail() {
  echo "FAILED: $*" >&2
  exit 1
}

[[ -n "${COREBANK_DEMO_USER_PASSWORD:-}" ]] || fail "COREBANK_DEMO_USER_PASSWORD is not set (it is in .env)"

token() { # token <login> [<password>]: an access token of a demo user (corebank-cli, development only)
  local access_token
  access_token=$(curl --silent --fail --max-time "$REQUEST_TIMEOUT_SECONDS" \
    --data client_id=corebank-cli --data grant_type=password --data-urlencode "username=$1" \
    --data-urlencode "password=${2:-$COREBANK_DEMO_USER_PASSWORD}" "$KEYCLOAK_URL$TOKEN_PATH" \
    | jq --raw-output .access_token) || fail "Keycloak at $KEYCLOAK_URL gave no token for $1"
  [[ -n "$access_token" && "$access_token" != null ]] || fail "Keycloak at $KEYCLOAK_URL gave no token for $1"
  echo "$access_token"
}

# post <token> <path> <correlation id> <idempotency key or ""> [<JSON body>]: the answer's body, or the HTTP status and
# the problem's errorCode on failure (problem details carry no personal data).
post() {
  local answer status body
  local headers=(--header "Authorization: Bearer $1" --header "X-Correlation-Id: $3")
  [[ -z "$4" ]] || headers+=(--header "Idempotency-Key: $4")
  [[ -z "${5:-}" ]] || headers+=(--header 'Content-Type: application/json' --data "$5")
  answer=$(curl --silent --max-time "$REQUEST_TIMEOUT_SECONDS" --request POST "${headers[@]}" \
    --write-out '\n%{http_code}' "$GATEWAY_URL$2") || fail "POST $2: no answer from the gateway at $GATEWAY_URL"
  status=${answer##*$'\n'}
  body=${answer%$'\n'*}
  [[ "$status" == 2?? ]] || fail "POST $2 answered $status $(jq --raw-output '.errorCode // empty' <<<"$body" 2>/dev/null)"
  echo "$body"
}

open_account() { # open_account <customer id> <holder name> <TCKN> <opening deposit> <label>: prints the account
  local account
  account=$(post "$admin_token" /api/v1/accounts "$run_id-account-$5" "" "$(jq --null-input --compact-output \
    --arg customer "$1" --arg holder "$2" --arg tckn "$3" --arg deposit "$4" \
    '{customerId: $customer, holderName: $holder, holderTckn: $tckn, currency: "TRY", openingDeposit: $deposit}')")
  echo "account   $(jq --raw-output .accountId <<<"$account")  $5, opening deposit $4 TRY" >&2
  echo "$account"
}

# transfer <token> <source account> <target account> <amount> <expected status> <label>: prints the transfer's id
transfer() {
  local answer status
  answer=$(post "$1" /api/v1/transfers "$run_id-$6" "$run_id-$6" "$(jq --null-input --compact-output \
    --arg source "$(jq --raw-output .accountId <<<"$2")" --arg target "$(jq --raw-output .iban <<<"$3")" \
    --arg beneficiary "$(jq --raw-output .holderName <<<"$3")" --arg amount "$4" \
    '{sourceAccountId: $source, targetIban: $target, beneficiaryName: $beneficiary,
      amount: {amount: $amount, currency: "TRY"}, channel: "INTERNET_BANKING"}')")
  status=$(jq --raw-output .status <<<"$answer")
  [[ "$status" == "$5" ]] || fail "transfer $6 ended $status, not $5"
  echo "transfer  $(jq --raw-output .transferId <<<"$answer")  $6, $4 TRY: $status" >&2
  jq --raw-output .transferId <<<"$answer"
}

# new_alerts <token> <account id>...: "<rule> <account id> <alert id>" of every undecided alert on the accounts
new_alerts() {
  local aml_token=$1 page=0 answer
  shift
  while :; do
    answer=$(curl --silent --fail --max-time "$REQUEST_TIMEOUT_SECONDS" --header "Authorization: Bearer $aml_token" \
      "$GATEWAY_URL/api/v1/aml/alerts?status=NEW&reason=INVESTIGATION&page=$page&size=$ALERT_PAGE_SIZE") \
      || fail "the gateway at $GATEWAY_URL did not answer with the alert queue"
    jq --raw-output '.items[] | select(.accountId | IN($ARGS.positional[])) | "\(.ruleId) \(.accountId) \(.alertId)"' \
      --args "$@" <<<"$answer"
    page=$((page + 1))
    jq --exit-status --argjson read "$((page * ALERT_PAGE_SIZE))" '.totalItems > $read' <<<"$answer" >/dev/null || return 0
  done
}
