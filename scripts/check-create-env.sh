#!/usr/bin/env bash
# Checks how a .env is made and completed (create-env.sh, update-env.sh) in a directory of its own, never on this
# working tree's .env: a new one is complete, a second run changes nothing, a missing key comes back and one in use stays,
# a .env from before ADR-0029 is moved, and no output shows a secret. Whether the services accept the values is what the
# compose smoke tests check. Needs openssl.
set -euo pipefail
cd "$(dirname "$0")/.."

readonly PII_KEY='^1:[A-Za-z0-9+/]{43}=$'
readonly HMAC_KEY='^[A-Za-z0-9+/]{43}=$'
readonly PASSWORD='^[0-9a-f]{48}$'

fail() {
  echo "check-create-env.sh: $*" >&2
  exit 1
}

sandbox=$(mktemp -d)
trap 'rm -r "$sandbox"' EXIT
mkdir "$sandbox/scripts"
cp .env.example "$sandbox"
cp scripts/env-file.sh scripts/create-env.sh scripts/update-env.sh "$sandbox/scripts"
cd "$sandbox"
# shellcheck source=scripts/env-file.sh
source scripts/env-file.sh

expect_form() { # expect_form <name> <pattern>
  [[ "$(value_in .env "$1")" =~ $2 ]] || fail "$1 does not have the form its kind needs"
}

run_quietly() { # run_quietly <script>: runs it, and fails if it printed any secret of the .env it leaves
  local output name
  output=$("$1")
  while IFS= read -r name; do
    [[ -z "$(value_in .env "$name")" || "$output" != *"$(value_in .env "$name")"* ]] || fail "$1 printed $name"
  done < <(sed -n 's/^\([A-Z][A-Z0-9_]*\)=$/\1/p' .env.example)
}

run_quietly scripts/create-env.sh
[[ "$(find .env -perm 600)" == .env ]] || fail "others than its owner may read the new .env"
while IFS= read -r name; do
  [[ "$OPTIONAL_KEYS" == *" $name "* || -n "$(value_in .env "$name")" ]] || fail "$name has no value in a new .env"
done < <(sed -n 's/^\([A-Z][A-Z0-9_]*\)=.*/\1/p' .env.example)
expect_form ACCOUNT_PII_KEYS "$PII_KEY"
expect_form AML_IBAN_INDEX_KEY "$HMAC_KEY"
expect_form TRANSFER_IDEMPOTENCY_HMAC_KEY "$HMAC_KEY"
expect_form KAFKA_ADMIN_PASSWORD "$PASSWORD"
expect_form ITGC_CONTROLS_CLIENT_SECRET "$PASSWORD"
passwords=$(sed -n 's/^[A-Z_]*_PASSWORD=//p' .env)
[[ -z "$(sort <<< "$passwords" | uniq -d)" ]] || fail "two passwords of a new .env are the same"

cp .env complete
run_quietly scripts/create-env.sh
cmp -s .env complete || fail "a second run changed a complete .env"

# One secret and one setting are gone, one key stands twice: the last one counts, as for docker compose.
grep -v '^AUDIT_PII_KEYS=\|^GATEWAY_PORT=' complete > .env
echo "ACCOUNT_PII_KEYS=2:in-use" >> .env
run_quietly scripts/create-env.sh
expect_form AUDIT_PII_KEYS "$PII_KEY"
[[ "$(value_in .env GATEWAY_PORT)" == "$(value_in .env.example GATEWAY_PORT)" ]] || fail "GATEWAY_PORT did not come back"
[[ "$(value_in .env ACCOUNT_PII_KEYS)" == 2:in-use ]] || fail "a key in use was replaced"

# From before ADR-0029: every service used the administrator's name and password.
{
  grep -v '_DB_USERNAME=\|_DB_PASSWORD=\|^POSTGRES_ADMIN_' complete
  for service in ACCOUNT TRANSFER AUDIT NOTIFICATION OPEN_BANKING; do
    echo "${service}_DB_USERNAME=shared"
    echo "${service}_DB_PASSWORD=shared-password"
  done
} > .env
run_quietly scripts/create-env.sh
[[ "$(value_in .env POSTGRES_ADMIN_USERNAME) $(value_in .env POSTGRES_ADMIN_PASSWORD)" == "shared shared-password" ]] \
  || fail "the shared user did not become the administrator"
[[ "$(value_in .env AUDIT_DB_USERNAME)" == "$(value_in .env.example AUDIT_DB_USERNAME)" ]] \
  || fail "audit-service did not get a role of its own"
expect_form AUDIT_DB_PASSWORD "$PASSWORD"
expect_form ITGC_DB_PASSWORD "$PASSWORD"

# A secret of a kind nobody described stops the script and leaves no .env.
rm .env
echo "NEW_KIND_OF_VALUE=" >> .env.example
if scripts/create-env.sh > /dev/null 2>&1; then fail "an unknown kind of secret was accepted"; fi
[[ -z "$(find . -maxdepth 1 -name '.env*' ! -name .env.example)" ]] || fail "a failed run left a .env behind"

echo "Creating and completing a .env: as documented"
