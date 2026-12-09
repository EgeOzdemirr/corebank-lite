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
readonly NOTIFIED_TOPICS=(banking.transfers.posted.v1 banking.transfers.failed.v1 banking.transfers.reversed.v1)

allow() { # allow <user> <kafka-acls.sh arguments...>
  local user="$1" output
  shift
  # kafka-acls.sh prints its errors on standard output, with the ACLs it added; the output is kept to show them.
  if ! output=$("$KAFKA_ACLS" --bootstrap-server "$BOOTSTRAP" --command-config "$ADMIN_CLIENT_CONFIG" --add \
      --allow-principal "User:$user" "$@" 2>&1); then
    refused "$user" "$output"
  fi
}

refused() { # refused <user> <kafka-acls.sh output>
  local cause
  cause=$(grep -m 1 -E 'Exception|Error' <<< "$2" || tail -n 3 <<< "$2")
  echo "acls.sh: could not add an ACL for User:$1: $cause" >&2
  if grep -q SecurityDisabledException <<< "$2"; then
    echo "acls.sh: this broker has no authorizer, so it was started from an older infra/kafka/start-kafka.sh." \
      "Recreate it: docker compose up -d --force-recreate kafka" >&2
  fi
  exit 1
}

# A producer's topics, by name prefix, with the idempotent producer's cluster right (ADR-0007).
producer() { # producer <user> <topic prefix>
  allow "$1" --operation Write --topic "$2" --resource-pattern-type prefixed
  allow "$1" --operation IdempotentWrite --cluster
}

# A consumer's group prefix and dead-letter topic (ADR-0010); its topics are granted by the caller.
consumer() { # consumer <user>
  allow "$1" --operation Read --group "corebank.$1." --resource-pattern-type prefixed
  allow "$1" --operation Write --topic "banking.dlt.$1"
  allow "$1" --operation IdempotentWrite --cluster
}

producer account-service "$ACCOUNT_TOPICS"
producer transfer-service "$TRANSFER_TOPICS"
producer open-banking-service "$CONSENT_TOPICS"

consumer audit-service
allow audit-service --operation Read --topic "$ACCOUNT_TOPICS" --resource-pattern-type prefixed
allow audit-service --operation Read --topic "$TRANSFER_TOPICS" --resource-pattern-type prefixed
allow audit-service --operation Read --topic "$CONSENT_TOPICS" --resource-pattern-type prefixed

consumer notification-service
for topic in "${NOTIFIED_TOPICS[@]}"; do
  allow notification-service --operation Read --topic "$topic"
done
echo "acls.sh: access control lists are in place"
