#!/usr/bin/env bash
# Kafka's access control lists (ADR-0025): each service may do only what its role needs, and anything not listed here
# is refused (allow.everyone.if.no.acl.found=false). The producers write only their own topics; the consumers read the
# topics they consume, only under their own consumer group prefix corebank.<service>. (ADR-0010), and write only their
# own dead-letter topic. Nobody but admin reads a dead-letter topic. P4's aml-monitor gets no ACL here: its grants
# (READ under corebank.aml-monitor.) are listed in the handover notes and added with its user.
#
# Usage: acls.sh <bootstrap server> <admin client config>; run by init-kafka.sh. Adding an ACL that exists changes
# nothing, so the script runs on every start.
set -euo pipefail

readonly BOOTSTRAP="$1"
readonly ADMIN_CLIENT_CONFIG="$2"
readonly KAFKA_ACLS=/opt/kafka/bin/kafka-acls.sh
readonly ACCOUNT_TOPICS=banking.accounts.
readonly TRANSFER_TOPICS=banking.transfers.
readonly CONSENT_TOPICS=banking.consents.
readonly PAYMENT_TOPICS=banking.payments.
readonly NOTIFIED_TOPICS=(banking.transfers.posted.v1 banking.transfers.failed.v1 banking.transfers.reversed.v1)

# shellcheck source=infra/kafka/kafka-calls.sh
source "$(dirname "$0")/kafka-calls.sh"

allow() { # allow <users, separated by commas> <kafka-acls.sh arguments...>; every user gets every listed right
  local users="$1" principals=() user
  shift
  for user in ${users//,/ }; do principals+=(--allow-principal "User:$user"); done
  in_parallel "adding an ACL for $users ($*)" \
    "$KAFKA_ACLS" --bootstrap-server "$BOOTSTRAP" --command-config "$ADMIN_CLIENT_CONFIG" --add "${principals[@]}" "$@"
}

explain_refusal() { # explain_refusal <kafka-acls.sh output file>
  if grep -q SecurityDisabledException "$1"; then
    echo "acls.sh: this broker has no authorizer, so it was started from an older infra/kafka/start-kafka.sh." \
      "Recreate it: docker compose up -d --force-recreate kafka" >&2
  fi
}

# Each call grants one set of rights on one set of resources of one pattern type: the tool adds every combination
# of its users, operations and resources, so only grants that share all three are merged into one call.

# The producers' topics, by name prefix (ADR-0007).
allow account-service --operation Write --topic "$ACCOUNT_TOPICS" --resource-pattern-type prefixed
allow transfer-service --operation Write --topic "$TRANSFER_TOPICS" --resource-pattern-type prefixed
allow open-banking-service --operation Write --topic "$CONSENT_TOPICS" --topic "$PAYMENT_TOPICS" \
  --resource-pattern-type prefixed

# The idempotent producers' cluster right, for every service that writes (ADR-0007, ADR-0010).
allow "account-service,transfer-service,open-banking-service,audit-service,notification-service" \
  --operation IdempotentWrite --cluster

# A consumer's group prefix and dead-letter topic (ADR-0010); its topics are granted below.
consumer() { # consumer <user>
  allow "$1" --operation Read --group "corebank.$1." --resource-pattern-type prefixed
  allow "$1" --operation Write --topic "banking.dlt.$1"
}

consumer audit-service
allow audit-service --operation Read --topic "$ACCOUNT_TOPICS" --topic "$TRANSFER_TOPICS" --topic "$CONSENT_TOPICS" \
  --topic "$PAYMENT_TOPICS" --resource-pattern-type prefixed

consumer notification-service
notified_topics=()
for topic in "${NOTIFIED_TOPICS[@]}"; do notified_topics+=(--topic "$topic"); done
allow notification-service --operation Read "${notified_topics[@]}"

wait_for_calls acls.sh explain_refusal || exit 1
echo "acls.sh: access control lists are in place"
