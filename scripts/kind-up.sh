#!/usr/bin/env bash
# Runs corebank-lite on a local kind cluster (ADR-0027): creates the cluster unless it exists, builds the images with
# compose and loads them into the node, creates the development certificates and the Secrets from .env, applies the
# infrastructure, waits for it, then applies the services and waits for them. Run it again after a change; the
# cluster is removed with `kind delete cluster --name corebank-lite`. A pod restarts when its image changed; after a
# change to .env, run it again and restart the services (`kubectl -n corebank rollout restart deployment`). PostgreSQL and
# Kafka keep their administrator's password in their storage (docs/inside-the-setup.md).
#
# The gateway and Keycloak are published on localhost:8083 and localhost:8180, the ports compose uses: stop the
# compose stack first (`docker compose stop`, which keeps its data). Needs docker, kind and kubectl, and a .env with
# every key .env.example lists. The Secrets are made from .env on the fly: no secret is written to a file.
set -euo pipefail

readonly CLUSTER=corebank-lite
readonly NAMESPACE=corebank
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
readonly ROOT
readonly ENV_FILE="$ROOT/.env"
readonly TLS_DIRECTORY="$ROOT/infra/tls/generated"
readonly KIND_CONFIG="$ROOT/infra/k8s/kind/cluster.yaml"
readonly INFRASTRUCTURE="$ROOT/infra/k8s/overlays/kind/infrastructure"
readonly OVERLAY="$ROOT/infra/k8s/overlays/kind"
readonly PUBLISHED_PORTS=(8083 8180)
readonly WAIT_TIMEOUT=10m
# The image certs-init of compose uses, only because it ships OpenSSL.
readonly CERTIFICATE_TOOL_IMAGE=apache/kafka:4.3.1
readonly SERVICES=(account-service transfer-service audit-service notification-service open-banking-service aml-monitor
  itgc-controls gateway)
readonly BUILT_INFRASTRUCTURE=(redis kafka keycloak postgres-databases)
readonly INFRASTRUCTURE_WORKLOADS=(statefulset/postgres deployment/redis statefulset/kafka deployment/keycloak
  deployment/prometheus)
readonly JOBS=(postgres-databases kafka-init)
readonly SETUP_JOBS=app.kubernetes.io/component
readonly CONTENT_TAG_LENGTH=12
# Evidence packs name the commit the images are built from (ADR-0034).
BUILD_REVISION="$(git -C "$ROOT" describe --always --dirty --abbrev=40 --exclude='*')"
readonly BUILD_REVISION
IMAGE_REWRITES=(-e "s#COREBANK_REVISION: unknown\$#COREBANK_REVISION: $BUILD_REVISION#")

fail() {
  echo "kind-up.sh: $*" >&2
  exit 1
}

step() {
  echo "==> $*"
}

env_value() { # env_value <name>: the last value of <name> in .env
  local line
  line="$(grep "^$1=" "$ENV_FILE" | tail -n 1 || true)"
  printf '%s' "${line#*=}"
}

# Each Secret as "<secret> <key>[=<.env name>] ...", over several lines where long: a key without a name takes the
# .env value of the same name. PostgreSQL's administrator is used by no service; each service has a role of its own
# (ADR-0029).
readonly SECRETS=(
  "postgres-env POSTGRES_USER=POSTGRES_ADMIN_USERNAME POSTGRES_PASSWORD=POSTGRES_ADMIN_PASSWORD"
  "postgres-databases-env ACCOUNT_DB_USERNAME ACCOUNT_DB_PASSWORD TRANSFER_DB_USERNAME TRANSFER_DB_PASSWORD
    AUDIT_DB_USERNAME AUDIT_DB_PASSWORD NOTIFICATION_DB_USERNAME NOTIFICATION_DB_PASSWORD OPEN_BANKING_DB_USERNAME
    OPEN_BANKING_DB_PASSWORD AML_DB_USERNAME AML_DB_PASSWORD ITGC_DB_USERNAME ITGC_DB_PASSWORD"
  "redis-env REDIS_TRANSFER_SERVICE_USERNAME REDIS_TRANSFER_SERVICE_PASSWORD REDIS_GATEWAY_USERNAME
    REDIS_GATEWAY_PASSWORD"
  "kafka-env KAFKA_ADMIN_PASSWORD"
  "kafka-init-env KAFKA_ADMIN_PASSWORD KAFKA_ACCOUNT_SERVICE_PASSWORD KAFKA_TRANSFER_SERVICE_PASSWORD
    KAFKA_AUDIT_SERVICE_PASSWORD KAFKA_NOTIFICATION_SERVICE_PASSWORD KAFKA_OPEN_BANKING_SERVICE_PASSWORD
    KAFKA_AML_MONITOR_PASSWORD KAFKA_ITGC_CONTROLS_PASSWORD KAFKA_GATEWAY_PASSWORD"
  "keycloak-env KC_BOOTSTRAP_ADMIN_USERNAME=KEYCLOAK_ADMIN_USERNAME KC_BOOTSTRAP_ADMIN_PASSWORD=KEYCLOAK_ADMIN_PASSWORD
    COREBANK_DEMO_USER_PASSWORD COREBANK_AML_USER_PASSWORD COREBANK_ITGC_USER_PASSWORD COREBANK_INFOSEC_USER_PASSWORD
    TRANSFER_SERVICE_CLIENT_SECRET OPEN_BANKING_SERVICE_CLIENT_SECRET DEMO_TPP_CLIENT_SECRET ITGC_CONTROLS_CLIENT_SECRET
    AUDIT_SERVICE_CLIENT_SECRET"
  "account-service-env ACCOUNT_DB_USERNAME ACCOUNT_DB_PASSWORD KAFKA_ACCOUNT_SERVICE_PASSWORD ACCOUNT_PII_KEYS
    ACCOUNT_TCKN_INDEX_KEY"
  "transfer-service-env TRANSFER_DB_USERNAME TRANSFER_DB_PASSWORD
    KAFKA_TRANSFER_SERVICE_PASSWORD TRANSFER_PII_KEYS TRANSFER_IDEMPOTENCY_HMAC_KEY REDIS_TRANSFER_SERVICE_USERNAME
    REDIS_TRANSFER_SERVICE_PASSWORD TRANSFER_SERVICE_CLIENT_SECRET"
  "audit-service-env AUDIT_DB_USERNAME AUDIT_DB_PASSWORD AUDIT_PII_KEYS AUDIT_SUBJECT_INDEX_KEY
    KAFKA_AUDIT_SERVICE_PASSWORD AUDIT_SERVICE_CLIENT_SECRET"
  "notification-service-env NOTIFICATION_DB_USERNAME NOTIFICATION_DB_PASSWORD
    KAFKA_NOTIFICATION_SERVICE_PASSWORD"
  "open-banking-service-env OPEN_BANKING_DB_USERNAME OPEN_BANKING_DB_PASSWORD
    KAFKA_OPEN_BANKING_SERVICE_PASSWORD OPEN_BANKING_SERVICE_CLIENT_SECRET OPEN_BANKING_PII_KEYS"
  "aml-monitor-env AML_DB_USERNAME AML_DB_PASSWORD KAFKA_AML_MONITOR_PASSWORD AML_PII_KEYS AML_IBAN_INDEX_KEY"
  "itgc-controls-env ITGC_DB_USERNAME ITGC_DB_PASSWORD KAFKA_ITGC_CONTROLS_PASSWORD ITGC_CONTROLS_CLIENT_SECRET ITGC_PII_KEYS
    POSTGRES_ADMIN_USERNAME ACCOUNT_DB_USERNAME TRANSFER_DB_USERNAME AUDIT_DB_USERNAME NOTIFICATION_DB_USERNAME
    OPEN_BANKING_DB_USERNAME AML_DB_USERNAME GITHUB_ITGC_TOKEN"
  "gateway-env REDIS_GATEWAY_USERNAME REDIS_GATEWAY_PASSWORD KAFKA_GATEWAY_PASSWORD"
)

# Keys that may have no value: without the token ITGC-CM-01 reports SOURCE_UNAVAILABLE (ADR-0033).
readonly OPTIONAL_KEYS="GITHUB_ITGC_TOKEN"

# Each certificate Secret as "<secret> <file> ...", from infra/tls/generated.
readonly CERTIFICATE_SECRETS=(
  "service-ca ca.crt"
  "account-service-tls ca.crt server.crt server.key"
  "transfer-service-tls ca.crt transfer-service.crt transfer-service.key"
  "redis-tls ca.crt redis.crt redis.key"
  "kafka-tls ca.crt kafka.crt kafka.key"
)

check_prerequisites() {
  local tool entry pair pairs
  for tool in docker kind kubectl; do
    command -v "$tool" > /dev/null || fail "$tool is not installed"
  done
  [[ -f "$ENV_FILE" ]] || fail "$ENV_FILE is missing (copy .env.example and fill it in, README)"
  for entry in "${SECRETS[@]}"; do
    read -r -a pairs <<< "${entry//$'\n'/ }"
    for pair in "${pairs[@]:1}"; do
      [[ " $OPTIONAL_KEYS " != *" ${pair#*=} "* ]] || continue
      [[ -n "$(env_value "${pair#*=}")" ]] || fail "${pair#*=} has no value in .env (see .env.example)"
    done
  done
}

port_in_use() {
  (exec 3<> "/dev/tcp/127.0.0.1/$1") 2> /dev/null
}

create_cluster() {
  local port
  if grep -qx "$CLUSTER" <<< "$(kind get clusters 2> /dev/null)"; then
    step "Cluster $CLUSTER exists"
    return
  fi
  for port in "${PUBLISHED_PORTS[@]}"; do
    ! port_in_use "$port" || fail "localhost:$port is in use; stop the compose stack first (docker compose stop)"
  done
  step "Creating the kind cluster $CLUSTER"
  kind create cluster --config "$KIND_CONFIG"
}

load_images() {
  local name image tag images=()
  step "Building the images with compose"
  # Without build attestations, whose build time changes the image's id on every build: an unchanged image keeps its id.
  BUILDX_NO_DEFAULT_ATTESTATIONS=1 docker compose --project-directory "$ROOT" build "${SERVICES[@]}" \
    "${BUILT_INFRASTRUCTURE[@]}"
  # Each image is tagged by its content, so a pod restarts when its image changed and only then; the manifests name
  # the tag local, which the rendered manifests replace.
  for name in "${SERVICES[@]}" "${BUILT_INFRASTRUCTURE[@]}"; do
    image="corebank-lite/$name"
    tag="$(docker image inspect --format '{{.Id}}' "$image:local")"
    tag="${tag#sha256:}"
    tag="${tag:0:$CONTENT_TAG_LENGTH}"
    docker tag "$image:local" "$image:$tag"
    images+=("$image:$tag")
    IMAGE_REWRITES+=(-e "s#image: $image:local\$#image: $image:$tag#")
  done
  # Only the images built here: the node pulls the public ones (PostgreSQL, Prometheus) itself, since kind cannot load
  # a multi-platform image from Docker's containerd image store.
  step "Loading the images into the node"
  kind load docker-image --name "$CLUSTER" "${images[@]}"
  # The node keeps them; on the host they were only needed for the load (the images stay tagged local).
  docker image rm "${images[@]}" > /dev/null
}

create_certificates() {
  step "Development certificates (kept while valid)"
  docker run --rm --network none --user 0 --entrypoint /bin/sh -v "$ROOT/infra/tls:/tls" \
    "$CERTIFICATE_TOOL_IMAGE" /tls/generate-dev-certs.sh /tls/generated
}

secret_values() { # secret_values <key>[=<.env name>] ...: KEY=value lines for kubectl's --from-env-file
  local pair
  for pair in "$@"; do
    printf '%s=%s\n' "${pair%%=*}" "$(env_value "${pair#*=}")"
  done
}

apply_secret() { # apply_secret <kubectl create secret generic arguments>: creates or updates it
  kubectl create secret generic --namespace "$NAMESPACE" --dry-run=client -o yaml "$@" | kubectl apply -f - > /dev/null
}

create_secrets() {
  local entry file pairs files arguments
  step "Secrets from .env and the certificates"
  kubectl apply -f "$INFRASTRUCTURE/namespace.yaml" > /dev/null
  for entry in "${SECRETS[@]}"; do
    read -r -a pairs <<< "${entry//$'\n'/ }"
    apply_secret "${pairs[0]}" --from-env-file=<(secret_values "${pairs[@]:1}")
  done
  for entry in "${CERTIFICATE_SECRETS[@]}"; do
    read -r -a files <<< "${entry//$'\n'/ }"
    arguments=()
    for file in "${files[@]:1}"; do
      arguments+=("--from-file=$file=$TLS_DIRECTORY/$file")
    done
    apply_secret "${files[0]}" "${arguments[@]}"
  done
}

apply_rendered() { # apply_rendered <kustomization> [kubectl apply arguments]: with the images' content tags
  kubectl kustomize "$1" | sed "${IMAGE_REWRITES[@]}" | kubectl apply -f - "${@:2}"
}

# Kafka's pod may be replaced below, and never under a running detection (ADR-0028); apply_services starts it again. A
# cluster from before Kafka had a volume runs it as a Deployment, which would share the Service with the new pod.
stop_detection() {
  step "Stopping detection while Kafka may restart"
  if [[ -n "$(kubectl get deployment aml-monitor --namespace "$NAMESPACE" --ignore-not-found --output name)" ]]; then
    kubectl scale deployment/aml-monitor --namespace "$NAMESPACE" --replicas=0
    kubectl wait --namespace "$NAMESPACE" --for=delete --timeout="$WAIT_TIMEOUT" pod \
      --selector app.kubernetes.io/name=aml-monitor
  fi
  kubectl delete deployment kafka --namespace "$NAMESPACE" --ignore-not-found --cascade=foreground
}

apply_infrastructure() {
  local workload
  step "Infrastructure"
  apply_rendered "$INFRASTRUCTURE" --selector "$SETUP_JOBS!=setup"
  for workload in "${INFRASTRUCTURE_WORKLOADS[@]}"; do
    kubectl rollout status --namespace "$NAMESPACE" --timeout="$WAIT_TIMEOUT" "$workload"
  done
  # Jobs cannot be changed once created; their scripts are idempotent, so each run starts them anew, once the servers
  # they set up run their current version.
  kubectl delete job --namespace "$NAMESPACE" --ignore-not-found "${JOBS[@]}" > /dev/null
  apply_rendered "$INFRASTRUCTURE" --selector "$SETUP_JOBS=setup"
  kubectl wait --namespace "$NAMESPACE" --for=condition=complete --timeout="$WAIT_TIMEOUT" "${JOBS[@]/#/job/}"
}

apply_services() {
  local service
  step "Services"
  apply_rendered "$OVERLAY"
  for service in "${SERVICES[@]}"; do
    kubectl rollout status --namespace "$NAMESPACE" --timeout="$WAIT_TIMEOUT" "deployment/$service"
  done
}

check_prerequisites
create_cluster
kubectl config use-context "kind-$CLUSTER" > /dev/null
load_images
create_certificates
create_secrets
stop_detection
apply_infrastructure
apply_services
step "Ready: gateway http://localhost:8083, Keycloak http://localhost:8180;" \
  "Prometheus: kubectl -n $NAMESPACE port-forward deploy/prometheus 9095:9090"
