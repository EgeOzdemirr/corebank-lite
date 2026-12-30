#!/usr/bin/env bash
# One-shot set-up of the broker (ADR-0025), run by kafka-init in docker compose and by the end-to-end tests: the
# versioned event topics and the dead-letter topics with their partitions and retention, one SCRAM-SHA-512 user per
# service, and their access control lists (acls.sh, next to this script). Connects as admin over SASL_SSL, trusting only
# the development CA. KafkaSetup (setup/) does the work in one process. Running it again changes nothing: topics are
# created only if missing, an existing topic's retention is changed only if it differs, a password is written only if
# the user cannot log in with it, and existing ACLs stay. A compacted topic (COMPACTED_TOPICS, may be unset) keeps the
# latest message of every key for good and every message for at least RETENTION_MS, so its consumers have as long as on
# any other topic (ADR-0031).
#
# Needs KAFKA_BOOTSTRAP (default kafka:19093), KAFKA_ADMIN_PASSWORD, ca.crt in KAFKA_TLS_DIRECTORY, TOPICS,
# DEAD_LETTER_TOPICS, PARTITIONS, RETENTION_MS, DEAD_LETTER_RETENTION_MS, and one KAFKA_<SERVICE>_PASSWORD per user.
# The users are P1's services with the gateway, aml-monitor and itgc-controls, unless KAFKA_USERS lists others as
# user:PASSWORD_VARIABLE pairs: the standalone P4 project (docker-compose.p4.yml) lists aml-monitor, itgc-controls and the
# synthetic generator, whose user exists nowhere else (ADR-0028).
set -euo pipefail

readonly BOOTSTRAP="${KAFKA_BOOTSTRAP:-kafka:19093}"
readonly TLS_DIRECTORY="${KAFKA_TLS_DIRECTORY:-/etc/kafka/tls}"
readonly WORK_DIRECTORY=/tmp/kafka-init
readonly ADMIN_CLIENT_CONFIG="$WORK_DIRECTORY/admin.properties"
readonly GRANTS="$WORK_DIRECTORY/grants"
readonly MECHANISM=SCRAM-SHA-512
SCRIPTS_DIRECTORY="$(dirname "$0")"
readonly SCRIPTS_DIRECTORY
# user name and the variable that holds its password
readonly DEFAULT_USERS="account-service:KAFKA_ACCOUNT_SERVICE_PASSWORD transfer-service:KAFKA_TRANSFER_SERVICE_PASSWORD
  audit-service:KAFKA_AUDIT_SERVICE_PASSWORD notification-service:KAFKA_NOTIFICATION_SERVICE_PASSWORD
  open-banking-service:KAFKA_OPEN_BANKING_SERVICE_PASSWORD aml-monitor:KAFKA_AML_MONITOR_PASSWORD
  itgc-controls:KAFKA_ITGC_CONTROLS_PASSWORD gateway:KAFKA_GATEWAY_PASSWORD"
# Split on blanks and line breaks; read returns non-zero at the end of its input, which is expected here.
read -r -d '' -a SERVICE_USERS <<< "${KAFKA_USERS:-$DEFAULT_USERS}" || true
readonly SERVICE_USERS

fail() {
  echo "init-kafka.sh: $*" >&2
  exit 1
}

[[ -n "${KAFKA_ADMIN_PASSWORD:-}" ]] || fail "KAFKA_ADMIN_PASSWORD is not set (see .env.example)"

umask 077
mkdir -p "$WORK_DIRECTORY"
cat > "$ADMIN_CLIENT_CONFIG" <<PROPERTIES
bootstrap.servers=$BOOTSTRAP
security.protocol=SASL_SSL
sasl.mechanism=$MECHANISM
sasl.jaas.config=org.apache.kafka.common.security.scram.ScramLoginModule required username="admin" password="$KAFKA_ADMIN_PASSWORD";
ssl.truststore.type=PEM
ssl.truststore.location=$TLS_DIRECTORY/ca.crt
PROPERTIES

KAFKA_USER_NAMES="${SERVICE_USERS[*]%%:*}" bash "$SCRIPTS_DIRECTORY/acls.sh" > "$GRANTS" || fail "acls.sh failed"
# A short run of a small client: starting fast matters, not the speed afterwards. The client's own log is off: it calls
# a login with an old password an error, and KafkaSetup names every failure itself.
KAFKA_USERS="${SERVICE_USERS[*]}" java -Xmx128m -XX:+UseSerialGC -XX:TieredStopAtLevel=1 \
  -Dorg.apache.logging.log4j.level=OFF \
  -cp "$SCRIPTS_DIRECTORY/setup:/opt/kafka/libs/*" \
  io.github.egeozdemirr.corebank.kafkasetup.KafkaSetup "$ADMIN_CLIENT_CONFIG" "$GRANTS" \
  || fail "the topics, users or access control lists are incomplete (see the lines above)"
echo "init-kafka.sh: topics, users and access control lists are in place"
