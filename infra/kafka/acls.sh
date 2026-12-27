#!/usr/bin/env bash
# Kafka's access control lists (ADR-0025): each service may do only what its role needs, and anything not listed here
# is refused (allow.everyone.if.no.acl.found=false). The producers write only their own topics; the consumers read the
# topics they consume, only under their own consumer group prefix corebank.<service>. (ADR-0010), and write only their
# own dead-letter topic. Nobody but admin reads a dead-letter topic.
#
# Usage: KAFKA_USER_NAMES=<users> acls.sh <bootstrap server> <admin client config>; run by init-kafka.sh, which names
# the users it created. Adding an ACL that exists changes nothing, so the script runs on every start.
set -euo pipefail

readonly BOOTSTRAP="$1"
readonly ADMIN_CLIENT_CONFIG="$2"
readonly KAFKA_ACLS=/opt/kafka/bin/kafka-acls.sh
readonly ACCOUNT_TOPICS=banking.accounts.
readonly TRANSFER_TOPICS=banking.transfers.
readonly CONSENT_TOPICS=banking.consents.
readonly PAYMENT_TOPICS=banking.payments.
# P4's own events (ADR-0028).
readonly AML_TOPICS=banking.aml.
readonly ALERT_TOPIC=banking.aml.alerts.v1
readonly WHITELIST_TOPIC=banking.aml.whitelist.v1
# What aml-monitor only writes: the whitelist's suppressions and the openings of its notes (ADR-0031), and what is decided
# about alerts and cases, with the digests of closed cases' evidence, what became of its keys and records, and the notes
# refused for naming a party (ADR-0032, ADR-0034), and what staff looked at (ADR-0038).
readonly AML_RECORD_TOPICS=(banking.aml.suppressions.v1 banking.aml.whitelist-note-revealed.v1
  banking.aml.alert-triage.v1 banking.aml.cases.v1 banking.aml.personal-data-revealed.v1
  banking.aml.evidence-pack-generated.v1 banking.aml.evidence-key-revealed.v1
  banking.aml.evidence-key-destroyed.v1 banking.aml.case-record-deleted.v1
  banking.aml.party-name-refused.v1 banking.aml.viewed.v1)
readonly NOTIFIED_TOPICS=(banking.transfers.posted.v1 banking.transfers.failed.v1 banking.transfers.reversed.v1)
# What aml-monitor's detection reads; services/aml-monitor's MonitoredTopics names the same topics (ADR-0028). Its party
# hold reads banking.transfers.posted.v1 too (group corebank.aml-monitor.party-hold, ADR-0030), and the risk score's
# account customers and the account holders to screen again read banking.accounts.opened.v1 (groups
# corebank.aml-monitor.account-customers, ADR-0028, and corebank.aml-monitor.account-holders, ADR-0031).
readonly MONITORED_TOPICS=(banking.accounts.opened.v1 banking.transfers.posted.v1)
# What itgc-controls tests (ADR-0033): who made and who checked a transfer and a reversal, and what was decided about
# alerts and cases and deleted at the end of its retention period.
readonly CONTROLLED_TOPICS=(banking.transfers.posted.v1 banking.transfers.reversed.v1 banking.aml.alert-triage.v1
  banking.aml.cases.v1 banking.aml.case-record-deleted.v1 banking.aml.evidence-key-destroyed.v1)
readonly ITGC_TOPICS=banking.itgc.
# The requests the gateway refused (ADR-0036); its own topic, apart from every business event.
readonly REFUSED_ACCESS_TOPIC=banking.access.refused.v1
# What the synthetic generator publishes (tools/synthetic-generator, ADR-0028).
readonly GENERATED_TOPICS=(banking.accounts.opened.v1 banking.transfers.posted.v1)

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
      "Stop aml-monitor and recreate it: docker compose stop aml-monitor && docker compose up -d --force-recreate kafka" >&2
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
allow "account-service,transfer-service,open-banking-service,audit-service,notification-service,aml-monitor,itgc-controls,gateway" \
  --operation IdempotentWrite --cluster

# A consumer's group prefix and dead-letter topic (ADR-0010); its topics are granted below.
consumer() { # consumer <user>
  allow "$1" --operation Read --group "corebank.$1." --resource-pattern-type prefixed
  allow "$1" --operation Write --topic "banking.dlt.$1"
}

consumer audit-service
allow audit-service --operation Read --topic "$ACCOUNT_TOPICS" --topic "$TRANSFER_TOPICS" --topic "$CONSENT_TOPICS" \
  --topic "$PAYMENT_TOPICS" --topic "$AML_TOPICS" --topic "$ITGC_TOPICS" --resource-pattern-type prefixed
allow audit-service --operation Read --topic "$REFUSED_ACCESS_TOPIC"

consumer notification-service
notified_topics=()
for topic in "${NOTIFIED_TOPICS[@]}"; do notified_topics+=(--topic "$topic"); done
allow notification-service --operation Read "${notified_topics[@]}"

# aml-monitor (P4, ADR-0028) detects with Kafka Streams. Its application id starts with its group prefix
# (corebank.aml-monitor.detection), so the prefixed grants below cover its consumer group, its internal topics
# (<application id>-...-changelog and -repartition, which only it creates) and its transactional ids (exactly once).
# Kafka Streams keeps repartition topics without a time limit and deletes the records it has consumed: hence Delete.
# It reads only the topics its topology consumes; a rule that needs another topic adds it here in the same change.
consumer aml-monitor
monitored_topics=()
for topic in "${MONITORED_TOPICS[@]}"; do monitored_topics+=(--topic "$topic"); done
allow aml-monitor --operation Read "${monitored_topics[@]}"
# Its detection raises the alerts and its alert store reads them (group corebank.aml-monitor.alert-store); its outbox
# writes the sanctions whitelist and its detection reads it. Nobody else writes the whitelist: a forged entry would
# keep a sanctions match from raising its alert (ADR-0031).
allow aml-monitor --operation Read --operation Write --topic "$ALERT_TOPIC" --topic "$WHITELIST_TOPIC"
aml_record_topics=()
for topic in "${AML_RECORD_TOPICS[@]}"; do aml_record_topics+=(--topic "$topic"); done
allow aml-monitor --operation Write "${aml_record_topics[@]}"
allow aml-monitor --operation Create --operation Read --operation Write --operation Describe \
  --operation DescribeConfigs --operation Delete --topic corebank.aml-monitor. --resource-pattern-type prefixed
allow aml-monitor --operation Write --operation Describe --transactional-id corebank.aml-monitor. \
  --resource-pattern-type prefixed

# itgc-controls (P4, ADR-0033) is independent of what it tests: it reads the topics its controls look at and writes only
# its own events and its dead letters, nothing a controlled system reads or publishes.
consumer itgc-controls
controlled_topics=()
for topic in "${CONTROLLED_TOPICS[@]}"; do controlled_topics+=(--topic "$topic"); done
allow itgc-controls --operation Read "${controlled_topics[@]}"
allow itgc-controls --operation Write --topic "$ITGC_TOPICS" --resource-pattern-type prefixed

# The gateway writes what it refused and nothing else (ADR-0036). It is the one service everybody outside can reach, so
# its user reads no topic, belongs to no consumer group, and can put nothing among the business events.
allow gateway --operation Write --topic "$REFUSED_ACCESS_TOPIC"

# The synthetic generator (P4, ADR-0028) writes the topics it fills, and only where it has a user: the standalone P4
# project creates one, P1's stack never does, so synthetic transfers cannot reach P1's consumers or its audit trail.
if [[ " ${KAFKA_USER_NAMES:-} " == *" synthetic-generator "* ]]; then
  generated_topics=()
  for topic in "${GENERATED_TOPICS[@]}"; do generated_topics+=(--topic "$topic"); done
  allow synthetic-generator --operation Write "${generated_topics[@]}"
  allow synthetic-generator --operation IdempotentWrite --cluster
fi

wait_for_calls acls.sh explain_refusal || exit 1
echo "acls.sh: access control lists are in place"
