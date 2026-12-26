#!/usr/bin/env bash
# Checks what Kafka's data means to transaction monitoring across a restart or an update (ADR-0025, ADR-0028,
# ADR-0031), as a client of the running compose stack. compose-smoke.sh and compose-upgrade-smoke.sh run it around the
# restart; the state directory carries what was there before.
#
#   kafka-continuity.sh prepare <state directory>   two transfers of a structuring pattern (R01) whose third is still to
#                                                   come, an approved whitelist entry that suppresses a match, an event
#                                                   in every dead-letter topic; then notes Kafka's cluster id, the
#                                                   topics' ends and the groups' offsets
#   kafka-continuity.sh kept <state directory>      Kafka runs on the same storage: nothing of that is lost, the third
#                                                   transfer completes the pattern, and the match stays suppressed
#   kafka-continuity.sh emptied <state directory>   Kafka runs on new storage: the match is suppressed again, because
#                                                   aml-monitor announces the whitelist from its database
#
# From the host: needs docker, curl and jq, and COREBANK_DEMO_USER_PASSWORD and COREBANK_AML_USER_PASSWORD. Prints
# identifiers and counts only; the state directory holds synthetic accounts.
set -euo pipefail
export LC_ALL=C

# shellcheck source=scripts/demo-client.sh
source "$(dirname "$0")/demo-client.sh"

readonly LISTED_CUSTOMER=c1000000-0000-4000-8000-000000000003
# Invented for the synthetic lists, as in demo-alerts.sh.
readonly LISTED_NAME="Oğuzhan Erdemtepe"
readonly LISTED_TCKN=10000000214
# R01 needs three transfers from 45000.00 to below 50000.00 within 24 hours (aml-rules.yml).
readonly FIRST_AMOUNT=46500.00
readonly SECOND_AMOUNT=48000.00
readonly THIRD_AMOUNT=49000.00
readonly LISTED_PAYMENT_AMOUNT=10.00
readonly VALIDITY_DAYS=30
readonly NOTE="Another year of birth than the listed person has."
readonly WAIT_SECONDS=120
readonly POLL_SECONDS=3
# A new consumer waits about three seconds for its group before it reads anything, longer on a slow machine.
readonly READ_TIMEOUT_MS=8000
readonly READ_ATTEMPTS=5
readonly BROKEN_EVENT_TOPIC=banking.transfers.posted.v1
readonly DEAD_LETTER_TOPICS=(banking.dlt.audit-service banking.dlt.notification-service banking.dlt.aml-monitor)
readonly SUPPRESSIONS_TOPIC=banking.aml.suppressions.v1

[[ $# -eq 2 ]] || fail "usage: kafka-continuity.sh prepare|kept|emptied <state directory>"
command=$1
state=$2
[[ -n "${COREBANK_AML_USER_PASSWORD:-}" ]] || fail "COREBANK_AML_USER_PASSWORD is not set (it is in .env)"
run_id="kafka-continuity-$command-$(date +%Y%m%d%H%M%S)"
readonly command state run_id

kafka_tool() { # kafka_tool <script in Kafka's bin directory> <arguments...>, as admin
  docker compose exec -T kafka "/opt/kafka/bin/$1" --bootstrap-server kafka:19093 \
    --command-config /tmp/kafka/admin.properties "${@:2}"
}

# The storage's own name. An earlier revision kept it elsewhere in the container.
cluster_id() {
  docker compose exec -T kafka sh -c 'cat /var/lib/kafka/data/meta.properties /tmp/kafka/data/meta.properties 2> /dev/null || true' \
    | sed -n 's/^cluster\.id=//p' | head -n 1
}

topic_ends() { # "<topic>:<partition> <end offset>" of the event and dead-letter topics
  kafka_tool kafka-get-offsets.sh --topic 'banking\..*' | sed -n 's/^\(banking\.[^:]*:[0-9]*\):\([0-9]*\)$/\1 \2/p' | sort
}

group_offsets() { # "<group>/<topic>/<partition> <committed offset>" of every group on the event topics
  kafka_tool kafka-consumer-groups.sh --describe --all-groups 2> /dev/null \
    | awk '$2 ~ /^banking\./ && $4 ~ /^[0-9]+$/ { print $1 "/" $2 "/" $3 " " $4 }' | sort
}

messages_in() { # messages_in <topic>
  kafka_tool kafka-get-offsets.sh --topic "$1" | awk -F: '{ sum += $3 } END { print sum + 0 }'
}

# Every name of the first list with a lower number, or none, in the second.
lost_since() { # lost_since <file with what was there> <file with what is there now>
  awk 'NR == FNR { now[$1] = $2; next } !($1 in now) || now[$1] < $2 { print $1 ": " $2 " before, " \
    ($1 in now ? now[$1] : "none") " now" }' "$2" "$1"
}

eventually() { # eventually <what failed otherwise> <command...>: tries again until it succeeds or the time is up
  local failure=$1 deadline=$((SECONDS + WAIT_SECONDS))
  shift
  until "$@"; do
    ((SECONDS < deadline)) || fail "$failure"
    sleep "$POLL_SECONDS"
  done
}

aml() { # aml <token> <path below /api/v1/aml> <JSON body or "">: the answer's body of a POST
  post "$1" "/api/v1/aml$2" "$run_id" "" "${3:-}"
}

alerts_on() { # alerts_on <rule> <account id>: the undecided alerts' ids
  new_alerts "$(token amlanalyst1 "$COREBANK_AML_USER_PASSWORD")" "$2" | awk -v rule="$1" '$1 == rule { print $3 }'
}

has_alert() { # has_alert <rule> <account id>
  [[ -n "$(alerts_on "$@")" ]]
}

# The tool says nothing when its time is up before it has read. A topic that holds something and reads as empty was not
# read, so it is read again: counted as "none", it would look like a match that is no longer suppressed.
suppressions_on() { # suppressions_on <account id>: how many matches on the account were suppressed
  local attempt suppressions
  (($(messages_in "$SUPPRESSIONS_TOPIC") > 0)) || { echo 0; return; }
  for ((attempt = 1; attempt <= READ_ATTEMPTS; attempt++)); do
    suppressions=$(kafka_tool kafka-console-consumer.sh --topic "$SUPPRESSIONS_TOPIC" --from-beginning \
      --isolation-level read_committed --timeout-ms "$READ_TIMEOUT_MS" 2> /dev/null || true)
    if [[ -n "$suppressions" ]]; then
      grep -c -F "$1" <<<"$suppressions" || true
      return
    fi
  done
  fail "$SUPPRESSIONS_TOPIC holds messages, but none could be read in $READ_ATTEMPTS attempts"
}

payments=0
pay_listed() {
  payments=$((payments + 1))
  transfer "$(token customer2)" "$(< "$state/payer.json")" "$(< "$state/listed.json")" "$LISTED_PAYMENT_AMOUNT" POSTED \
    "to-listed-$payments" > /dev/null
}

is_suppressed_since() { # is_suppressed_since <count before>
  (($(suppressions_on "$(account_id listed)") > $1))
}

pays_and_is_suppressed() {
  local before
  before=$(suppressions_on "$(account_id listed)")
  pay_listed
  is_suppressed_since "$before"
}

account_id() { # account_id <name of the account's file>
  jq --raw-output .accountId "$state/$1.json"
}

structured_transfer() { # structured_transfer <amount>
  transfer "$(token customer1)" "$(< "$state/structuring.json")" "$(< "$state/collecting.json")" "$1" POSTED \
    "structured-${1%.*}" > /dev/null
}

# One message no consumer can read goes to every consumer's dead-letter topic (ADR-0010).
dead_letter_everywhere() {
  local topic counts=()
  for topic in "${DEAD_LETTER_TOPICS[@]}"; do counts+=("$(messages_in "$topic")"); done
  echo "not an event" | kafka_tool kafka-console-producer.sh --topic "$BROKEN_EVENT_TOPIC" > /dev/null
  for topic in "${!DEAD_LETTER_TOPICS[@]}"; do
    eventually "no dead letter arrived in ${DEAD_LETTER_TOPICS[$topic]}" \
      has_more_messages_than "${DEAD_LETTER_TOPICS[$topic]}" "${counts[$topic]}"
  done
}

has_more_messages_than() { # has_more_messages_than <topic> <count>
  (($(messages_in "$1") > $2))
}

prepare() {
  local alert entry
  mkdir -p "$state"
  admin_token=$(token accountadmin1)
  open_account "$CUSTOMER_ONE" "Zeynep Arslan" "$ZEYNEP_TCKN" 150000.00 "structuring" > "$state/structuring.json"
  open_account "$CUSTOMER_TWO" "Mehmet Demir" "$MEHMET_TCKN" 0.00 "collecting" > "$state/collecting.json"
  open_account "$CUSTOMER_TWO" "Mehmet Demir" "$MEHMET_TCKN" 1000.00 "payer" > "$state/payer.json"
  open_account "$LISTED_CUSTOMER" "$LISTED_NAME" "$LISTED_TCKN" 0.00 "listed" > "$state/listed.json"
  structured_transfer "$FIRST_AMOUNT"
  structured_transfer "$SECOND_AMOUNT"

  eventually "the listed name raised no alert" has_alert R05 "$(account_id listed)"
  alert=$(alerts_on R05 "$(account_id listed)" | head -n 1)
  entry=$(aml "$(token amlanalyst1 "$COREBANK_AML_USER_PASSWORD")" /sanctions-whitelist "$(jq --null-input \
    --arg alert "$alert" --arg note "$NOTE" --argjson days "$VALIDITY_DAYS" \
    '{alertId: $alert, reasonCode: "DIFFERENT_BIRTH_DATE", note: $note, validityDays: $days}')" \
    | jq --raw-output '.whitelistEntryId')
  aml "$(token amlsupervisor1 "$COREBANK_AML_USER_PASSWORD")" "/sanctions-whitelist/$entry/approval" "" > /dev/null
  eventually "the approved whitelist entry $entry suppresses nothing" pays_and_is_suppressed

  dead_letter_everywhere
  cluster_id > "$state/cluster"
  topic_ends > "$state/ends"
  group_offsets > "$state/offsets"
  [[ -s "$state/cluster" && -s "$state/ends" && -s "$state/offsets" ]] || fail "Kafka did not say what it holds"
  echo "ok: noted what Kafka holds ($(wc -l < "$state/ends" | tr -d ' ') partitions," \
    "$(wc -l < "$state/offsets" | tr -d ' ') committed offsets), whitelist entry $entry suppresses its match"
}

kept() {
  local lost known suppressed
  [[ "$(cluster_id)" == "$(< "$state/cluster")" ]] || fail "Kafka runs on new storage"
  topic_ends > "$state/ends-now"
  group_offsets > "$state/offsets-now"
  lost=$(lost_since "$state/ends" "$state/ends-now")
  [[ -z "$lost" ]] || fail "events are gone:"$'\n'"$lost"
  lost=$(lost_since "$state/offsets" "$state/offsets-now")
  [[ -z "$lost" ]] || fail "consumer offsets are gone:"$'\n'"$lost"
  echo "ok: Kafka kept every event, dead letter and consumer offset"

  ! has_alert R01 "$(account_id structuring)" || fail "two structured transfers raised R01, which needs three"
  structured_transfer "$THIRD_AMOUNT"
  eventually "the pattern begun before the restart raised no alert: detection lost its state" \
    has_alert R01 "$(account_id structuring)"
  echo "ok: a pattern that began before the restart raises its alert after it"

  known=$(alerts_on R05 "$(account_id listed)" | sort)
  suppressed=$(suppressions_on "$(account_id listed)")
  pay_listed
  eventually "the whitelisted match is no longer suppressed" is_suppressed_since "$suppressed"
  [[ "$(alerts_on R05 "$(account_id listed)" | sort)" == "$known" ]] || fail "a whitelisted match raised an alert"
  echo "ok: the whitelisted match stays suppressed"
}

emptied() {
  [[ "$(cluster_id)" != "$(< "$state/cluster")" ]] || fail "Kafka still runs on the storage that should be gone"
  eventually "the whitelist did not come back from the database: its match is not suppressed" pays_and_is_suppressed
  echo "ok: Kafka lost everything, and the whitelisted match is suppressed again"
}

case "$command" in
  prepare | kept | emptied) "$command" ;;
  *) fail "usage: kafka-continuity.sh prepare|kept|emptied <state directory>" ;;
esac
