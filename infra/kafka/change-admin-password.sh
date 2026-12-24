#!/usr/bin/env bash
# Changes the password of Kafka's own user, admin, in the running broker (ADR-0025). The user lives in Kafka's storage,
# which outlives the container, so a new KAFKA_ADMIN_PASSWORD alone would lock Kafka out of itself. Runs inside Kafka's
# container, logs in with the password the broker was started with and reads the new one from standard input, so that
# it stands on no command line of the host. Restart Kafka with the new password right after (docs/inside-the-setup.md).
set -euo pipefail

readonly ADMIN_CLIENT_CONFIG="${KAFKA_ADMIN_CLIENT_CONFIG:-/tmp/kafka/admin.properties}"
readonly BOOTSTRAP=localhost:9093
# Not the broker's heap, which this inherits: both share the container's memory limit.
export KAFKA_HEAP_OPTS=-Xmx128m

IFS= read -r new_password || true
if [[ ! "$new_password" =~ ^[A-Za-z0-9]{16,}$ ]]; then
  echo "change-admin-password.sh: give the new password on standard input: letters and digits, 16 or more" >&2
  exit 1
fi
/opt/kafka/bin/kafka-configs.sh --bootstrap-server "$BOOTSTRAP" --command-config "$ADMIN_CLIENT_CONFIG" \
  --alter --entity-type users --entity-name admin --add-config "SCRAM-SHA-512=[password=$new_password]" > /dev/null
echo "change-admin-password.sh: changed; restart Kafka with the new KAFKA_ADMIN_PASSWORD now"
