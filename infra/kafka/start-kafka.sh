#!/usr/bin/env bash
# Starts the single-node KRaft broker (ADR-0025) in the apache/kafka image, as docker compose and the end-to-end tests
# run it. Clients reach two listeners, both SASL_SSL with SCRAM-SHA-512: INTERNAL (kafka:19093) inside the container
# network and EXTERNAL (localhost, port KAFKA_ADVERTISED_HOST_PORT) for the host. The controller listens on the
# container's loopback interface only, so nothing outside the container reaches it, and no listener accepts plaintext.
# The broker's own user, admin, is created while the storage is formatted, because SCRAM users live in the cluster
# metadata and no client can authenticate before one exists; kafka-init creates the services' users and their access
# control lists (init-kafka.sh, acls.sh). Only what an ACL allows is permitted. The super users are admin and
# ANONYMOUS: the broker registers with its controller over the plaintext controller listener, where it has no name,
# and that listener is bound to the container's loopback interface, so no other client can ever be ANONYMOUS.
#
# Needs KAFKA_ADMIN_PASSWORD, and kafka.crt, kafka.key and ca.crt in KAFKA_TLS_DIRECTORY (certs-init,
# infra/tls/generate-dev-certs.sh). Writes the broker's settings and an admin client's settings
# (KAFKA_ADMIN_CLIENT_CONFIG, for the health check and operators) readable by the broker's user only. The image's own
# start script is not used: it cannot add a SCRAM user while formatting.
set -euo pipefail

readonly TLS_DIRECTORY="${KAFKA_TLS_DIRECTORY:-/etc/kafka/tls}"
readonly WORK_DIRECTORY=/tmp/kafka
readonly BROKER_CONFIG="$WORK_DIRECTORY/server.properties"
readonly ADMIN_CLIENT_CONFIG="${KAFKA_ADMIN_CLIENT_CONFIG:-$WORK_DIRECTORY/admin.properties}"
readonly KEYSTORE="$WORK_DIRECTORY/keystore.pem"
# The image declares a volume here; compose and Kubernetes mount one that outlives the container (ADR-0025).
readonly LOG_DIRECTORY=/var/lib/kafka/data
readonly INTERNAL_PORT=19093
readonly EXTERNAL_PORT=9093
readonly CONTROLLER_ADDRESS=127.0.0.1:29093
readonly MECHANISM=SCRAM-SHA-512
readonly ADMIN_USER=admin
readonly KAFKA_BIN=/opt/kafka/bin

fail() {
  echo "start-kafka.sh: $*" >&2
  exit 1
}

[[ -n "${KAFKA_ADMIN_PASSWORD:-}" ]] || fail "KAFKA_ADMIN_PASSWORD is not set (see .env.example)"
for file in kafka.crt kafka.key ca.crt; do
  [[ -r "$TLS_DIRECTORY/$file" ]] || fail "$TLS_DIRECTORY/$file is missing or unreadable (certs-init creates it)"
done

umask 077
mkdir -p "$WORK_DIRECTORY" "$LOG_DIRECTORY"
# Kafka reads a PEM key store as one file: the unencrypted PKCS#8 key followed by the certificate.
cat "$TLS_DIRECTORY/kafka.key" "$TLS_DIRECTORY/kafka.crt" > "$KEYSTORE"

scram_login() { # scram_login [<user> <password>]: a JAAS line; with no user, the server side only
  if [[ $# -eq 0 ]]; then
    echo "org.apache.kafka.common.security.scram.ScramLoginModule required;"
  else
    echo "org.apache.kafka.common.security.scram.ScramLoginModule required username=\"$1\" password=\"$2\";"
  fi
}

cat > "$BROKER_CONFIG" <<PROPERTIES
node.id=1
process.roles=broker,controller
controller.quorum.voters=1@$CONTROLLER_ADDRESS
listeners=INTERNAL://:$INTERNAL_PORT,EXTERNAL://:$EXTERNAL_PORT,CONTROLLER://$CONTROLLER_ADDRESS
advertised.listeners=INTERNAL://kafka:$INTERNAL_PORT,EXTERNAL://localhost:${KAFKA_ADVERTISED_HOST_PORT:-$EXTERNAL_PORT}
listener.security.protocol.map=INTERNAL:SASL_SSL,EXTERNAL:SASL_SSL,CONTROLLER:PLAINTEXT
inter.broker.listener.name=INTERNAL
controller.listener.names=CONTROLLER
sasl.enabled.mechanisms=$MECHANISM
sasl.mechanism.inter.broker.protocol=$MECHANISM
listener.name.internal.scram-sha-512.sasl.jaas.config=$(scram_login "$ADMIN_USER" "$KAFKA_ADMIN_PASSWORD")
listener.name.external.scram-sha-512.sasl.jaas.config=$(scram_login)
ssl.keystore.type=PEM
ssl.keystore.location=$KEYSTORE
ssl.truststore.type=PEM
ssl.truststore.location=$TLS_DIRECTORY/ca.crt
ssl.client.auth=none
authorizer.class.name=org.apache.kafka.metadata.authorizer.StandardAuthorizer
allow.everyone.if.no.acl.found=false
super.users=User:$ADMIN_USER;User:ANONYMOUS
log.dirs=$LOG_DIRECTORY
num.partitions=1
offsets.topic.replication.factor=1
transaction.state.log.replication.factor=1
transaction.state.log.min.isr=1
auto.create.topics.enable=false
PROPERTIES

cat > "$ADMIN_CLIENT_CONFIG" <<PROPERTIES
security.protocol=SASL_SSL
sasl.mechanism=$MECHANISM
sasl.jaas.config=$(scram_login "$ADMIN_USER" "$KAFKA_ADMIN_PASSWORD")
ssl.truststore.type=PEM
ssl.truststore.location=$TLS_DIRECTORY/ca.crt
PROPERTIES

# The log directory outlives the container: storage that is formatted already keeps its cluster id, which formatting
# must repeat, or Kafka refuses to start. It keeps its users too, so --add-scram then changes nothing, and another
# KAFKA_ADMIN_PASSWORD has to be made known to a running Kafka first (change-admin-password.sh).
existing_cluster_id="$(sed -n 's/^cluster\.id=//p' "$LOG_DIRECTORY/meta.properties" 2> /dev/null || true)"
"$KAFKA_BIN/kafka-storage.sh" format --config "$BROKER_CONFIG" --ignore-formatted \
  --cluster-id "${CLUSTER_ID:-${existing_cluster_id:-$("$KAFKA_BIN/kafka-storage.sh" random-uuid)}}" \
  --add-scram "$MECHANISM=[name=$ADMIN_USER,password=$KAFKA_ADMIN_PASSWORD]"
exec "$KAFKA_BIN/kafka-server-start.sh" "$BROKER_CONFIG"
