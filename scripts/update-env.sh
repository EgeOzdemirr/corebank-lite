#!/usr/bin/env bash
# Moves a .env from before ADR-0029, when every service used PostgreSQL's one user, to a role per service:
#   - POSTGRES_ADMIN_USERNAME and POSTGRES_ADMIN_PASSWORD get the shared user's name and password, which the data volume
#     knows (ACCOUNT_DB_USERNAME's and ACCOUNT_DB_PASSWORD's values), if they have no value yet;
#   - every <SERVICE>_DB_USERNAME that still names that user, or is empty, gets the service's role from .env.example,
#     and its <SERVICE>_DB_PASSWORD a new random value (openssl rand -hex 24).
# postgres-databases then creates the roles with those passwords and hands them their databases on the next
# "docker compose up" (infra/postgres/create-databases.sh). Run it again and it changes nothing: a service that already
# has a role of its own keeps its name and password. A .env made from today's .env.example needs nothing either.
#
# It also adds every key of .env.example the .env has no value for, because it came after the .env was made: secrets get
# random values, the others the example's (scripts/env-file.sh). A key that has a value is never replaced.
#
# Changes .env in place (back it up first, outside the repository) and prints names only, never a value of a password
# or a key.
set -euo pipefail
cd "$(dirname "$0")/.."
# shellcheck source=scripts/env-file.sh
source scripts/env-file.sh

readonly ENV_FILE=.env
readonly SERVICES=(ACCOUNT TRANSFER AUDIT NOTIFICATION OPEN_BANKING AML ITGC)

fail() {
  echo "update-env.sh: $*" >&2
  exit 1
}

[[ -f "$ENV_FILE" ]] || fail "$ENV_FILE is missing; scripts/create-env.sh makes one"
umask 077

admin=$(value_in "$ENV_FILE" POSTGRES_ADMIN_USERNAME)
if [[ -z "$admin" ]]; then
  admin=$(value_in "$ENV_FILE" ACCOUNT_DB_USERNAME)
  [[ -n "$admin" ]] || fail "neither POSTGRES_ADMIN_USERNAME nor ACCOUNT_DB_USERNAME has a value in $ENV_FILE"
  NEW_VALUE="$admin" set_value "$ENV_FILE" POSTGRES_ADMIN_USERNAME
  echo "update-env.sh: POSTGRES_ADMIN_USERNAME added, the user the services shared ($admin)"
fi
if [[ -z "$(value_in "$ENV_FILE" POSTGRES_ADMIN_PASSWORD)" ]]; then
  shared_password=$(value_in "$ENV_FILE" ACCOUNT_DB_PASSWORD)
  if [[ -n "$shared_password" ]]; then
    NEW_VALUE="$shared_password" set_value "$ENV_FILE" POSTGRES_ADMIN_PASSWORD
    echo "update-env.sh: POSTGRES_ADMIN_PASSWORD added, the shared user's password (ACCOUNT_DB_PASSWORD's value)"
  fi
  unset shared_password
fi

for service in "${SERVICES[@]}"; do
  role_name="${service}_DB_USERNAME"
  password_name="${service}_DB_PASSWORD"
  current=$(value_in "$ENV_FILE" "$role_name")
  [[ -z "$current" || "$current" == "$admin" ]] || continue
  role=$(value_in "$EXAMPLE_FILE" "$role_name")
  [[ -n "$role" && "$role" != "$admin" ]] || fail "$EXAMPLE_FILE names no role of its own in $role_name"
  NEW_VALUE="$role" set_value "$ENV_FILE" "$role_name"
  NEW_VALUE="$(random_password)" set_value "$ENV_FILE" "$password_name"
  echo "update-env.sh: $role_name ${current:-(empty)} -> $role; $password_name has a new random value"
done

add_missing_keys "$ENV_FILE"

echo "update-env.sh: done; scripts/update-stack.sh brings the running stack to it"
