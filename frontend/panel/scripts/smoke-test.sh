#!/usr/bin/env bash
# Starts the panel image and checks what its nginx promises (ADR-0022): the runtime configuration, the security headers
# with a fresh nonce per response, caching, the page fallback, the gateway proxy, the unprivileged user, and refusing
# to start without its settings. Usage: scripts/smoke-test.sh <image>
set -euo pipefail
# Checks read text through here-strings, not pipes: with pipefail, `grep -q` may exit at the first match while the
# writer is still writing, the writer gets SIGPIPE, and the pipeline fails although the text was there (SC2337).

image=${1:?usage: $0 <image>}
keycloak_url=http://localhost:8180
container=$(docker run -d --rm -p 127.0.0.1::8080 \
  -e PANEL_KEYCLOAK_URL="$keycloak_url" \
  -e PANEL_GATEWAY_URL=http://127.0.0.1:9 \
  "$image")
headers=$(mktemp)
trap 'docker rm -f "$container" > /dev/null; rm -f "$headers"' EXIT
address="http://$(docker port "$container" 8080/tcp | head -n 1)"

fail() {
  echo "FAIL: $1" >&2
  docker logs "$container" >&2 || true
  exit 1
}

header() { # header <path> <name>: the header's value, without the trailing carriage return
  curl -fsS -o /dev/null -D - "$address$1" | grep -i "^$2:" | head -n 1 | cut -d' ' -f2- | tr -d '\r'
}

for attempt in $(seq 1 30); do
  curl -fsS -o /dev/null "$address/" 2> /dev/null && break
  [ "$attempt" -eq 30 ] && fail "the panel did not answer"
  sleep 1
done

[ "$(docker exec "$container" id -u)" = "101" ] || fail "nginx does not run as uid 101"

config=$(curl -fsS "$address/config.json")
expected='{"keycloakUrl":"http://localhost:8180","realm":"corebank","clientId":"corebank-panel"}'
[ "$config" = "$expected" ] || fail "config.json is $config"
[ "$(header /config.json Cache-Control)" = "no-store" ] || fail "config.json may be cached"

page=$(curl -fsS -D "$headers" "$address/")
policy=$(grep -i '^Content-Security-Policy:' "$headers" | tr -d '\r')
nonce=$(printf '%s' "$policy" | sed -n "s/.*'nonce-\([0-9a-f]*\)'.*/\1/p")
[ -n "$nonce" ] || fail "no nonce in the policy: $policy"
grep -qi "ngCspNonce=\"$nonce\"" <<< "$page" || fail "the page does not carry the policy's nonce"
grep -q "__PANEL_CSP_NONCE__" <<< "$page" && fail "the nonce placeholder was left in the page"
second_nonce=$(header / Content-Security-Policy | sed -n "s/.*'nonce-\([0-9a-f]*\)'.*/\1/p")
[ "$second_nonce" != "$nonce" ] || fail "two responses share a nonce"
for directive in "script-src 'self';" "frame-ancestors 'none';" "connect-src 'self' $keycloak_url;" \
  "object-src 'none'"; do
  grep -qF "$directive" <<< "$policy" || fail "the policy lacks $directive"
done
grep -q "unsafe-inline" <<< "$policy" && fail "the policy allows inline code"
[ "$(header / X-Content-Type-Options)" = "nosniff" ] || fail "no nosniff"
[ "$(header / Referrer-Policy)" = "no-referrer" ] || fail "no Referrer-Policy"
[ "$(header / Cache-Control)" = "no-cache" ] || fail "the page may be cached without revalidation"
grep -q '[0-9]' <<< "$(header / Server)" && fail "the Server header names a version"

script=$(printf '%s' "$page" | grep -o 'main-[A-Za-z0-9_-]*\.js' | head -n 1)
[ -n "$script" ] || fail "no main script in the page"
grep -q immutable <<< "$(header "/$script" Cache-Control)" || fail "hashed scripts are not cached as immutable"
[ "$(curl -s -o /dev/null -w '%{http_code}' "$address/missing-$script")" = "404" ] || fail "a missing script is not 404"

grep -q '<panel-root' <<< "$(curl -fsS "$address/approvals/some-page")" || fail "a page path does not serve the panel"
# The audit page's path starts like the gateway's /audit/ but must still be the panel's own.
grep -q '<panel-root' <<< "$(curl -fsS "$address/audit-trail")" || fail "/audit-trail is not served by the panel"
[ "$(curl -s -o /dev/null -w '%{http_code}' "$address/api/v1/accounts")" = "502" ] \
  || fail "/api/ is not proxied to the gateway"
[ "$(curl -s -o /dev/null -w '%{http_code}' "$address/audit/records")" = "502" ] \
  || fail "/audit/ is not proxied to the gateway"

# `nginx -t` only checks the configuration and exits, so a check that wrongly passes cannot leave nginx running.
refuses_to_start() { # refuses_to_start <reason> <setting it must name> <docker run arguments...>
  local reason=$1 setting=$2 output
  shift 2
  if output=$(docker run --rm "$@" "$image" nginx -t 2>&1); then
    fail "the panel started $reason"
  fi
  grep -q "set $setting" <<< "$output" || fail "the panel did not say why it refused: $output"
}
refuses_to_start "without PANEL_KEYCLOAK_URL" PANEL_KEYCLOAK_URL -e PANEL_GATEWAY_URL=http://127.0.0.1:9
refuses_to_start "with a Keycloak address that would change its policy" PANEL_KEYCLOAK_URL \
  -e PANEL_KEYCLOAK_URL="http://localhost:8180; script-src *" -e PANEL_GATEWAY_URL=http://127.0.0.1:9
refuses_to_start "with a Keycloak address of two lines" PANEL_KEYCLOAK_URL \
  -e PANEL_KEYCLOAK_URL="$(printf 'http://localhost:8180\nhttp://evil')" -e PANEL_GATEWAY_URL=http://127.0.0.1:9
# The resolver lands in nginx's configuration, so it may only be an address, not more of nginx's parameters.
refuses_to_start "with a DNS resolver that adds parameters" PANEL_DNS_RESOLVER \
  -e PANEL_KEYCLOAK_URL=http://localhost:8180 -e PANEL_GATEWAY_URL=http://127.0.0.1:9 \
  -e PANEL_DNS_RESOLVER="127.0.0.11 valid=1d"

echo "Panel smoke test passed"
