#!/usr/bin/env bash
# Starts the whole system with docker compose and checks it the way a client and an attacker on the host would see it
# (ADR-0015, ADR-0024): everything healthy, a request with a token through the gateway, none without one, no service
# port published, no service reachable from the edge network, and the panel's settings served. Needs a complete .env
# and curl and jq on the host; it leaves the containers running (CI removes them with docker compose down -v).
set -euo pipefail
cd "$(dirname "$0")/.."

readonly WAIT_SECONDS=600
readonly REALM_PATH=/realms/corebank/protocol/openid-connect/token
readonly CHECK_TIMEOUT_SECONDS=5
# Every port a service listens on: HTTP, gRPC and management. None may be published (ADR-0015, ADR-0018).
readonly UNPUBLISHED_PORTS=(
  account-service:8080 account-service:9090 account-service:8090
  transfer-service:8081 transfer-service:8091
  audit-service:8082 audit-service:8092
  notification-service:8094
  gateway:8093
)

# The last value .env gives a name (a later line overrides an earlier one, as docker compose reads it), or a default.
env_value() {
  local value
  value=$(grep "^$1=" .env | tail -n 1 | cut -d= -f2- || true)
  echo "${value:-$2}"
}

fail() {
  echo "FAILED: $*" >&2
  exit 1
}

passed() {
  echo "ok: $*"
}

http_status() {
  curl --silent --output /dev/null --max-time "$CHECK_TIMEOUT_SECONDS" --write-out '%{http_code}' "$@"
}

[[ -f .env ]] || fail ".env is missing; copy .env.example and fill it in (README, Run it)"
gateway_url="http://localhost:$(env_value GATEWAY_PORT 8083)"
keycloak_url="http://localhost:$(env_value KEYCLOAK_HOST_PORT 8180)"
panel_url="http://localhost:$(env_value PANEL_HOST_PORT 4200)"
readonly gateway_url keycloak_url panel_url

docker compose up --detach --build --wait --wait-timeout "$WAIT_SECONDS"
passed "every service is running and healthy"

token=$(curl --silent --fail --max-time "$CHECK_TIMEOUT_SECONDS" \
  --data client_id=corebank-cli --data grant_type=password --data username=accountadmin1 \
  --data-urlencode "password=$(env_value COREBANK_DEMO_USER_PASSWORD '')" \
  "$keycloak_url$REALM_PATH" | jq --raw-output .access_token)
[[ -n "$token" && "$token" != null ]] || fail "no token from Keycloak at $keycloak_url"

status=$(http_status --header "Authorization: Bearer $token" "$gateway_url/api/v1/accounts")
[[ "$status" == 200 ]] || fail "GET /api/v1/accounts through the gateway with a token answered $status, not 200"
passed "the gateway serves a request with a token"

status=$(http_status "$gateway_url/api/v1/accounts")
[[ "$status" == 401 ]] || fail "GET /api/v1/accounts through the gateway without a token answered $status, not 401"
passed "the gateway refuses a request without a token"

# docker compose port fails for a port that is not published; some versions print ":0" instead.
for service_port in "${UNPUBLISHED_PORTS[@]}"; do
  published=$(docker compose port "${service_port%%:*}" "${service_port##*:}" 2>/dev/null || true)
  if [[ -n "$published" && "$published" != ":0" ]]; then
    fail "$service_port is published at $published"
  fi
done
passed "no service port is published"

# Whether the panel's container gets any HTTP answer from the address, whatever its status: the panel is on the edge
# network only, so it reaches the gateway and never a service behind it.
panel_reaches() {
  local response
  response=$(docker compose exec -T panel wget --server-response --spider --timeout "$CHECK_TIMEOUT_SECONDS" "$1" \
    2>&1 || true)
  grep --quiet 'HTTP/' <<<"$response"
}

panel_reaches http://gateway:8083/ || fail "the panel's container gets no answer from the gateway"
for service_address in account-service:8080 transfer-service:8081 audit-service:8082; do
  if panel_reaches "http://$service_address/"; then
    fail "the panel's container reaches $service_address directly"
  fi
done
passed "the edge network reaches the gateway, not the services"

status=$(http_status "$panel_url/config.json")
[[ "$status" == 200 ]] || fail "the panel's /config.json answered $status, not 200"
passed "the panel serves its settings"
