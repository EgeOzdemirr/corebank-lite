#!/usr/bin/env bash
# Checks that Kafka on Kubernetes keeps what it holds when its pod is replaced (ADR-0025, ADR-0027): applies
# infra/k8s/base/kafka alone to a kind cluster of its own, whose storage provider backs the volume, writes events (some in
# transactions, as detection does), deletes the pod and looks for them again. Then it changes the admin user's password
# the documented way (docs/inside-the-setup.md) and replaces the pod once more. kafka-init runs only at the start, so
# topics, users, access control lists and the cluster id must come from the volume.
#
# Needs docker, kind and kubectl. Publishes no port, touches no other cluster and no .env, makes its own certificates and
# passwords, and deletes the cluster at the end. CI runs it; it needs about 2 GB of memory.
set -euo pipefail
cd "$(dirname "$0")/.."

readonly CLUSTER=corebank-kafka-storage
readonly NAMESPACE=corebank
readonly IMAGE=corebank-lite/kafka:kind-storage
readonly CERTIFICATE_TOOL_IMAGE=apache/kafka:4.3.1
readonly WAIT_TIMEOUT=5m
readonly POD=kafka-0
readonly EVENT_TOPIC=banking.transfers.posted.v1
readonly COMPACTED_TOPIC=banking.aml.whitelist.v1
readonly EVENTS=200
readonly TRANSACTION_MS=50
readonly READ_TIMEOUT_MS=8000
# The tools run beside the broker, whose heap setting they would inherit, within the pod's memory limit.
readonly TOOL_HEAP=KAFKA_HEAP_OPTS=-Xmx128m
readonly GROUP=corebank.audit-service.kind-storage-check
readonly SERVICE_USERS=(ACCOUNT_SERVICE TRANSFER_SERVICE AUDIT_SERVICE NOTIFICATION_SERVICE OPEN_BANKING_SERVICE
  AML_MONITOR ITGC_CONTROLS GATEWAY)

fail() {
  echo "FAILED: $*" >&2
  exit 1
}

passed() {
  echo "ok: $*"
}

# Never the caller's current context: a cluster of theirs may be selected.
kube() {
  kubectl --kubeconfig "$work/kubeconfig" --namespace "$NAMESPACE" "$@"
}

kafka_tool() { # kafka_tool <script in Kafka's bin directory> <arguments...>, as admin inside the pod
  kube exec --stdin "$POD" -- env "$TOOL_HEAP" "/opt/kafka/bin/$1" --bootstrap-server localhost:9093 \
    --command-config /tmp/kafka/admin.properties "${@:2}"
}

clean_up() {
  local status=$?
  if ((status != 0)) && [[ -s "$work/kubeconfig" ]]; then
    kube get pods,persistentvolumeclaims,events >&2 || true
    kube logs "$POD" --tail=80 >&2 || true
    kube logs job/kafka-init --tail=40 >&2 || true
  fi
  kind delete cluster --name "$CLUSTER" > /dev/null 2>&1 || true
  docker image rm "$IMAGE" > /dev/null 2>&1 || true
  rm -r "$work"
}

apply_secret() { # apply_secret <kubectl create secret generic arguments>: creates or updates it
  kube create secret generic --dry-run=client --output yaml "$@" | kube apply --filename - > /dev/null
}

create_secrets() {
  local user
  docker run --rm --network none --user 0 --entrypoint /bin/sh -v "$PWD/infra/tls:/tls:ro" -v "$work/tls:/generated" \
    "$CERTIFICATE_TOOL_IMAGE" /tls/generate-dev-certs.sh /generated > /dev/null
  printf 'KAFKA_ADMIN_PASSWORD=%s\n' "$(openssl rand -hex 24)" > "$work/kafka-env"
  cp "$work/kafka-env" "$work/kafka-init-env"
  for user in "${SERVICE_USERS[@]}"; do
    printf 'KAFKA_%s_PASSWORD=%s\n' "$user" "$(openssl rand -hex 24)" >> "$work/kafka-init-env"
  done
  apply_secret kafka-env --from-env-file="$work/kafka-env"
  apply_secret kafka-init-env --from-env-file="$work/kafka-init-env"
  apply_secret kafka-tls --from-file="$work/tls/ca.crt" --from-file="$work/tls/kafka.crt" \
    --from-file="$work/tls/kafka.key"
  apply_secret service-ca --from-file="$work/tls/ca.crt"
}

write_events() {
  # Its transactions are ended through the Service, as the broker reaches itself there.
  kafka_tool kafka-producer-perf-test.sh --topic "$EVENT_TOPIC" --num-records "$EVENTS" --record-size 200 \
    --throughput 100 --transactional-id kind-storage-check --transaction-duration-ms "$TRANSACTION_MS" > /dev/null
  echo "entry:state" | kafka_tool kafka-console-producer.sh --topic "$COMPACTED_TOPIC" \
    --reader-property parse.key=true --reader-property key.separator=: > /dev/null
}

committed_events() { # what a consumer of committed events reads, from the beginning
  { kafka_tool kafka-console-consumer.sh --topic "$EVENT_TOPIC" --from-beginning --group "$1" \
    --isolation-level read_committed --timeout-ms "$READ_TIMEOUT_MS" 2> /dev/null || true; } | wc -l | tr -d ' '
}

# Everything that must be the same afterwards: cluster id, topics' ends, a group's offsets, users and rights.
holdings() {
  kube exec "$POD" -- sed -n '/^cluster\.id=/p' /var/lib/kafka/data/meta.properties
  kafka_tool kafka-get-offsets.sh --topic 'banking\..*' | sort
  kafka_tool kafka-consumer-groups.sh --describe --group "$GROUP" 2> /dev/null | awk '{ print $2, $3, $4 }' | sort
  kafka_tool kafka-configs.sh --describe --entity-type users 2> /dev/null | grep -o "user-principal '[^']*'" | sort
  kafka_tool kafka-acls.sh --list | sort
}

replaced_pod_kept() { # replaced_pod_kept <uid of the pod before> <what happened>
  kube rollout status statefulset/kafka --timeout="$WAIT_TIMEOUT" > /dev/null
  [[ "$(pod_uid)" != "$1" ]] || fail "the pod was not replaced"
  holdings > "$work/after"
  diff "$work/before" "$work/after" >&2 || fail "Kafka does not hold what it held before ($2)"
  events=$(committed_events "$GROUP-$2")
  [[ "$events" == "$EVENTS" ]] || fail "$events of $EVENTS events can be read ($2)"
}

pod_uid() {
  kube get pod "$POD" --output jsonpath='{.metadata.uid}'
}

for tool in docker kind kubectl openssl; do
  command -v "$tool" > /dev/null || fail "$tool is not installed"
done
! grep -qx "$CLUSTER" <<< "$(kind get clusters 2> /dev/null)" || fail "a cluster $CLUSTER exists already"
work=$(mktemp -d)
readonly work
mkdir "$work/tls"
trap clean_up EXIT

docker build --quiet --tag "$IMAGE" infra/kafka > /dev/null
node_image=$(sed -n 's/^ *image: \(kindest\/node:.*\)$/\1/p' infra/k8s/kind/cluster.yaml)
kind create cluster --name "$CLUSTER" --image "$node_image" --kubeconfig "$work/kubeconfig" --wait "$WAIT_TIMEOUT"
kind load docker-image --name "$CLUSTER" "$IMAGE"
kube create namespace "$NAMESPACE" > /dev/null
create_secrets
kubectl kustomize infra/k8s/base/kafka | sed "s#image: corebank-lite/kafka\$#image: $IMAGE#" \
  | kube apply --filename - > /dev/null
kube rollout status statefulset/kafka --timeout="$WAIT_TIMEOUT"
kube wait --for=condition=complete --timeout="$WAIT_TIMEOUT" job/kafka-init > /dev/null
passed "Kafka runs with its topics and users"

write_events
events=$(committed_events "$GROUP")
[[ "$events" == "$EVENTS" ]] || fail "$events of $EVENTS events can be read"
holdings > "$work/before"
grep -q "^$COMPACTED_TOPIC:.*:1\$" "$work/before" || fail "the message on $COMPACTED_TOPIC is not there"
grep -q "user-principal 'aml-monitor'" "$work/before" || fail "the services' users are not there"

before=$(pod_uid)
kube delete pod "$POD" > /dev/null
replaced_pod_kept "$before" deleted-pod
passed "a new pod holds the same cluster id, events, offsets, users and rights"

printf 'KAFKA_ADMIN_PASSWORD=%s\n' "$(openssl rand -hex 24)" > "$work/new-kafka-env"
sed 's/^KAFKA_ADMIN_PASSWORD=//' "$work/new-kafka-env" \
  | kube exec --stdin "$POD" -- bash /opt/corebank/change-admin-password.sh > /dev/null
apply_secret kafka-env --from-env-file="$work/new-kafka-env"
before=$(pod_uid)
kube rollout restart statefulset/kafka > /dev/null
replaced_pod_kept "$before" new-password
passed "Kafka starts with a changed admin password and still holds everything"
