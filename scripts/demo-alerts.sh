#!/usr/bin/env bash
# Synthetic transfers that raise transaction monitoring alerts (ADR-0028), for the AML pages of the management panel
# (README, Demo). They go through the gateway as a client's would; aml-monitor detects them as it would any other. Each
# run opens new accounts, so running it again adds another set.
#
#   R01 structuring           customer1 sends three amounts just below the approval threshold from one account
#   R04 new account           customer2 sends a large amount from an account opened moments ago; customer1's three count
#                             too, each on its own
#   R05 sanctions screening   an account is opened in a name from the synthetic EU list, and customer2 pays it: two
#                             alerts on one account and listed entry, which a case takes in together (ADR-0032)
#
#   docker compose --profile demo run --rm demo-alerts  # inside compose (no tools needed on the host)
#   scripts/demo-alerts.sh                              # from the host: needs curl, jq, COREBANK_DEMO_USER_PASSWORD and
#                                                       # COREBANK_AML_USER_PASSWORD
#
# Waits until the alerts are in the queue. Prints identifiers and statuses only; never an IBAN or a TCKN.
set -euo pipefail
# One order for the expected and the raised alerts, whatever the host's locale.
export LC_ALL=C

# shellcheck source=scripts/demo-client.sh
source "$(dirname "$0")/demo-client.sh"

# Has no login: nobody pays from this account.
readonly LISTED_CUSTOMER=c1000000-0000-4000-8000-000000000003
# Invented for the synthetic lists (services/aml-monitor/src/main/resources/sanctions/eu-fsf.xml).
readonly LISTED_NAME="Oğuzhan Erdemtepe"
readonly LISTED_TCKN=10000000214
# R01 counts transfers from 45000.00 to below 50000.00, R04 a new account's from 35000.00 (aml-rules.yml).
readonly STRUCTURED_AMOUNTS=(46500.00 48000.00 49000.00)
readonly LARGE_AMOUNT=40000.00
readonly LISTED_PAYMENT_AMOUNT=1500.00
readonly ALERT_WAIT_SECONDS=90
readonly ALERT_PAGE_SIZE=100

run_id="demo-alerts-$(date +%Y%m%d%H%M%S)"
readonly run_id
[[ -n "${COREBANK_AML_USER_PASSWORD:-}" ]] || fail "COREBANK_AML_USER_PASSWORD is not set (it is in .env)"

account_id() { # account_id <account>
  jq --raw-output .accountId <<<"$1"
}

# new_alerts <token> <account id>...: "<rule> <account id> <alert id>" of every undecided alert on the accounts
new_alerts() {
  local aml_token=$1 page=0 answer
  shift
  while :; do
    answer=$(curl --silent --fail --max-time "$REQUEST_TIMEOUT_SECONDS" --header "Authorization: Bearer $aml_token" \
      "$GATEWAY_URL/api/v1/aml/alerts?status=NEW&page=$page&size=$ALERT_PAGE_SIZE") \
      || fail "the gateway at $GATEWAY_URL did not answer with the alert queue"
    jq --raw-output '.items[] | select(.accountId | IN($ARGS.positional[])) | "\(.ruleId) \(.accountId) \(.alertId)"' \
      --args "$@" <<<"$answer"
    page=$((page + 1))
    jq --exit-status --argjson read "$((page * ALERT_PAGE_SIZE))" '.totalItems > $read' <<<"$answer" >/dev/null || return 0
  done
}

echo "Alerts through $GATEWAY_URL, correlation ids starting with $run_id"
admin_token=$(token accountadmin1)
structuring=$(open_account "$CUSTOMER_ONE" "Zeynep Arslan" "$ZEYNEP_TCKN" 150000.00 "customer1-structuring")
collecting=$(open_account "$CUSTOMER_TWO" "Mehmet Demir" "$MEHMET_TCKN" 1000.00 "customer2-collecting")
just_opened=$(open_account "$CUSTOMER_TWO" "Mehmet Demir" "$MEHMET_TCKN" 60000.00 "customer2-new")
listed=$(open_account "$LISTED_CUSTOMER" "$LISTED_NAME" "$LISTED_TCKN" 1000.00 "listed-name")

customer_one_token=$(token customer1)
for amount in "${STRUCTURED_AMOUNTS[@]}"; do
  transfer "$customer_one_token" "$structuring" "$collecting" "$amount" POSTED "structured-${amount%.*}" >/dev/null
done
customer_two_token=$(token customer2)
transfer "$customer_two_token" "$just_opened" "$collecting" "$LARGE_AMOUNT" POSTED "large" >/dev/null
transfer "$customer_two_token" "$just_opened" "$listed" "$LISTED_PAYMENT_AMOUNT" POSTED "to-listed-name" >/dev/null

structuring_id=$(account_id "$structuring")
just_opened_id=$(account_id "$just_opened")
listed_id=$(account_id "$listed")
expected=$(sort <<EXPECTED
R01 $structuring_id
R04 $structuring_id
R04 $structuring_id
R04 $structuring_id
R04 $just_opened_id
R05 $listed_id
R05 $listed_id
EXPECTED
)
echo "Waiting for the alerts (at most $ALERT_WAIT_SECONDS s)" >&2
aml_token=$(token amlanalyst1 "$COREBANK_AML_USER_PASSWORD")
deadline=$((SECONDS + ALERT_WAIT_SECONDS))
until raised=$(new_alerts "$aml_token" "$structuring_id" "$just_opened_id" "$listed_id" | sort) \
  && [[ "$(cut -d ' ' -f 1,2 <<<"$raised")" == "$expected" ]]; do
  ((SECONDS < deadline)) || fail "the alerts differ from the expected ones; raised:"$'\n'"${raised:-none}"
  sleep 2
done
while read -r rule account alert; do
  echo "alert     $alert  $rule on account $account"
done <<<"$raised"

echo "Done. In the panel: open a case from an alert (amlanalyst1, Alerts), take it on, propose its closure and let"
echo "amlsupervisor1 decide (Cases); see README, Demo."
