#!/usr/bin/env bash
# Accounts that break the access rules on purpose (ADR-0033), to show that the IT general controls find them: roles the
# matrix keeps apart, a leaver's account that still works, one that nobody in the human resources list owns and one that
# nobody uses. itgc-violations.json lists them with every finding they must cause. They have no password, so nobody can
# log in as one of them. Keycloak's administrator adds them; the realm file never holds them.
#
#   docker compose --profile demo run --rm itgc-violations seed    # add the accounts; again changes nothing
#   docker compose --profile demo run --rm itgc-violations check   # is every expected finding there?
#   docker compose --profile demo run --rm itgc-violations remove  # delete them again
#
# From the host it needs curl, jq, KEYCLOAK_ADMIN_USERNAME and KEYCLOAK_ADMIN_PASSWORD (seed, remove) or
# COREBANK_ITGC_USER_PASSWORD (check). The controls run every six hours and a minute after itgc-controls starts, so
# "docker compose restart itgc-controls" is the short way to a new run. A test without an answer, as the one for unused
# accounts until Keycloak has recorded logins for 60 days, is printed as such: it is neither found nor clean.
set -euo pipefail

readonly GATEWAY_URL="${GATEWAY_URL:-http://localhost:8083}"
readonly KEYCLOAK_URL="${KEYCLOAK_URL:-http://localhost:8180}"
readonly REALM_URL="$KEYCLOAK_URL/admin/realms/corebank"
readonly REQUEST_TIMEOUT_SECONDS=10
VIOLATIONS="$(dirname "$0")/itgc-violations.json"
readonly VIOLATIONS

fail() {
  echo "FAILED: $*" >&2
  exit 1
}

require() { # require <name>: the variable must have a value
  [[ -n "${!1:-}" ]] || fail "$1 is not set (it is in .env)"
}

token() { # token <realm> <client> <login> <password>
  local access_token
  access_token=$(curl --silent --fail --max-time "$REQUEST_TIMEOUT_SECONDS" --data "client_id=$2" \
    --data grant_type=password --data-urlencode "username=$3" --data-urlencode "password=$4" \
    "$KEYCLOAK_URL/realms/$1/protocol/openid-connect/token" | jq --raw-output '.access_token // empty') || true
  [[ -n "$access_token" ]] || fail "Keycloak at $KEYCLOAK_URL gave no token for $3"
  echo "$access_token"
}

realm() { # realm <method> <path> [<JSON body>]: Keycloak's admin API as its administrator
  local body=()
  [[ -z "${3:-}" ]] || body=(--header 'Content-Type: application/json' --data "$3")
  curl --silent --show-error --fail --max-time "$REQUEST_TIMEOUT_SECONDS" --request "$1" \
    --header "Authorization: Bearer $admin_token" ${body[@]+"${body[@]}"} "$REALM_URL$2" \
    || fail "$1 $2 in Keycloak's admin API failed"
}

read_itgc() { # read_itgc <path below /api/v1/itgc>
  curl --silent --show-error --fail --max-time "$REQUEST_TIMEOUT_SECONDS" \
    --header "Authorization: Bearer $reviewer_token" "$GATEWAY_URL/api/v1/itgc$1" \
    || fail "GET /api/v1/itgc$1 through the gateway failed"
}

account_id() { # account_id <login>: empty if there is no such account
  realm GET "/users?exact=true&username=$1" | jq --raw-output '.[0].id // empty'
}

login_as_administrator() {
  require KEYCLOAK_ADMIN_USERNAME
  require KEYCLOAK_ADMIN_PASSWORD
  admin_token=$(token master admin-cli "$KEYCLOAK_ADMIN_USERNAME" "$KEYCLOAK_ADMIN_PASSWORD")
}

seed() {
  local account login id role roles
  login_as_administrator
  while read -r account; do
    login=$(jq --raw-output .username <<<"$account")
    if [[ -z "$(account_id "$login")" ]]; then
      realm POST /users "$(jq --compact-output 'del(.realmRoles) + {enabled: true}' <<<"$account")"
    fi
    id=$(account_id "$login")
    roles='[]'
    while read -r role; do
      roles=$(jq --compact-output --argjson role "$(realm GET "/roles/$role")" '. + [$role]' <<<"$roles")
    done < <(jq --raw-output '.realmRoles[]' <<<"$account")
    [[ "$roles" == '[]' ]] || realm POST "/users/$id/role-mappings/realm" "$roles"
    echo "added     $login  $(jq --raw-output '.realmRoles | join(" ")' <<<"$account")"
  done < <(jq --compact-output '.accounts[]' "$VIOLATIONS")
  echo "The controls' next run must find:"
  jq --raw-output '.expectedFindings[] | "expected  \(.control) \(.code) \(.login)"' "$VIOLATIONS"
}

remove() {
  local login id
  login_as_administrator
  while read -r login; do
    id=$(account_id "$login")
    [[ -n "$id" ]] || continue
    realm DELETE "/users/$id"
    echo "removed   $login"
  done < <(jq --raw-output '.accounts[].username' "$VIOLATIONS")
}

unavailable_tests() { # "<control> <test> <reason>" of each test without an answer in the controls' latest runs
  local control run_id
  while read -r control; do
    run_id=$(read_itgc "/control-runs?control=$control&limit=1" | jq --raw-output '.runs[0].id // empty')
    [[ -n "$run_id" ]] || fail "$control has not run yet"
    read_itgc "/control-runs/$run_id" \
      | jq --raw-output '.controlId as $control | .unavailableTests[] | "\($control) \(.test) \(.reason)"'
  done < <(jq --raw-output '[.expectedFindings[].control] | unique[]' "$VIOLATIONS")
}

check() {
  local open unavailable control code login reason missing=0
  require COREBANK_ITGC_USER_PASSWORD
  reviewer_token=$(token corebank corebank-cli itgcreviewer1 "$COREBANK_ITGC_USER_PASSWORD")
  open=$(read_itgc /findings \
    | jq --raw-output '.findings[] | select(.state == "OPEN") | "\(.controlId) \(.code) \(.subjectName)"')
  unavailable=$(unavailable_tests)
  # Short options: the demo image has BusyBox's grep, which knows no long ones.
  while read -r control code login; do
    if grep -qxF "$control $code $login" <<<"$open"; then
      echo "found     $control $code $login"
    elif reason=$(grep "^$control $code " <<<"$unavailable"); then
      echo "no answer $control $code $login: ${reason##* }"
    else
      echo "MISSING   $control $code $login"
      missing=$((missing + 1))
    fi
  done < <(jq --raw-output '.expectedFindings[] | "\(.control) \(.code) \(.login)"' "$VIOLATIONS")
  [[ "$missing" -eq 0 ]] || fail "$missing expected findings are missing; have the controls run since seed?"
}

case "${1:-}" in
  seed | check | remove) "$1" ;;
  *) fail "usage: $0 seed|check|remove" ;;
esac
