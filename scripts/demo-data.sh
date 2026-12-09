#!/usr/bin/env bash
# Synthetic demo data for the walkthrough in the README (Demo): opens three accounts and makes four transfers through
# the gateway, the way a client would, so every rule and the audit trail apply. Leaves one transfer waiting for a
# checker and one posted transfer to reverse, both for the management panel. Each run opens new accounts, so running it
# again adds another set and never meets the daily limit of an earlier one.
#
#   docker compose --profile demo run --rm demo-data    # inside compose (no tools needed on the host)
#   scripts/demo-data.sh                                # from the host: needs curl, jq and COREBANK_DEMO_USER_PASSWORD
#
# Prints identifiers and statuses only; never an IBAN or a TCKN (CLAUDE.md, forbidden patterns).
set -euo pipefail

readonly GATEWAY_URL="${GATEWAY_URL:-http://localhost:8083}"
readonly KEYCLOAK_URL="${KEYCLOAK_URL:-http://localhost:8180}"
readonly TOKEN_PATH=/realms/corebank/protocol/openid-connect/token
readonly REQUEST_TIMEOUT_SECONDS=10
readonly CUSTOMER_ONE=c1000000-0000-4000-8000-000000000001
readonly CUSTOMER_TWO=c1000000-0000-4000-8000-000000000002
# Algorithm-valid synthetic TCKNs (CLAUDE.md: synthetic data only).
readonly ZEYNEP_TCKN=10000000146
readonly MEHMET_TCKN=10000000078
# TRY needs a checker STRICTLY above 50000.00 (transfer-service's policy); the amounts sit clearly on either side.
readonly BELOW_THRESHOLD_AMOUNT=1250.00
readonly REVERSIBLE_AMOUNT=750.00
readonly ABOVE_THRESHOLD_AMOUNT=60000.00
readonly RETURN_AMOUNT=300.00
# One prefix per run: the idempotency keys stay unique, and the audit trail can be filtered by correlation id.
run_id="demo-$(date +%Y%m%d%H%M%S)"
readonly run_id

fail() {
  echo "FAILED: $*" >&2
  exit 1
}

[[ -n "${COREBANK_DEMO_USER_PASSWORD:-}" ]] || fail "COREBANK_DEMO_USER_PASSWORD is not set (it is in .env)"

token() { # token <login>: an access token of a demo user (corebank-cli, development only)
  local access_token
  access_token=$(curl --silent --fail --max-time "$REQUEST_TIMEOUT_SECONDS" \
    --data client_id=corebank-cli --data grant_type=password --data-urlencode "username=$1" \
    --data-urlencode "password=$COREBANK_DEMO_USER_PASSWORD" "$KEYCLOAK_URL$TOKEN_PATH" \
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

echo "Demo data through $GATEWAY_URL, correlation ids starting with $run_id"
admin_token=$(token accountadmin1)
zeynep_current=$(open_account "$CUSTOMER_ONE" "Zeynep Arslan" "$ZEYNEP_TCKN" 150000.00 "customer1-current")
zeynep_savings=$(open_account "$CUSTOMER_ONE" "Zeynep Arslan" "$ZEYNEP_TCKN" 20000.00 "customer1-savings")
mehmet_current=$(open_account "$CUSTOMER_TWO" "Mehmet Demir" "$MEHMET_TCKN" 5000.00 "customer2-current")

customer_one_token=$(token customer1)
transfer "$customer_one_token" "$zeynep_current" "$mehmet_current" "$BELOW_THRESHOLD_AMOUNT" POSTED "rent" >/dev/null
transfer "$customer_one_token" "$zeynep_current" "$mehmet_current" "$REVERSIBLE_AMOUNT" POSTED "duplicate" >/dev/null
transfer "$customer_one_token" "$zeynep_current" "$zeynep_savings" "$ABOVE_THRESHOLD_AMOUNT" PENDING_APPROVAL \
  "savings" >/dev/null
transfer "$(token customer2)" "$mehmet_current" "$zeynep_current" "$RETURN_AMOUNT" POSTED "refund" >/dev/null

echo "Done. In the panel: approve the 60000.00 transfer (checker1, Approvals), request the reversal of the 750.00"
echo "one (reverser1, Transfers) and decide it (checker2, Reversals); see README, Demo."
