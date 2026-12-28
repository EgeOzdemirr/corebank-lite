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
# It also adds keys that came after a .env was made, only where they have no value, so a key in use is never replaced:
# data encrypted with it could not be read again. AML_PII_KEYS and AML_IBAN_INDEX_KEY (ADR-0030), ITGC_PII_KEYS
# (ADR-0034) and AUDIT_SUBJECT_INDEX_KEY (ADR-0039) get random keys of .env.example's form (openssl rand -base64 32), COREBANK_AML_USER_PASSWORD (the AML staff's logins, ADR-0028) and the
# passwords of the control reviewers, the information security officers and itgc-controls' Kafka user and Keycloak client
# (ADR-0033) random ones (openssl rand -hex 24).
# ITGC_DB_NAME gets .env.example's value.
#
# Changes .env in place (back it up first, outside the repository) and prints names only, never a value of a password
# or a key.
set -euo pipefail
cd "$(dirname "$0")/.."

readonly ENV_FILE=.env
readonly EXAMPLE_FILE=.env.example
readonly SERVICES=(ACCOUNT TRANSFER AUDIT NOTIFICATION OPEN_BANKING AML ITGC)

fail() {
  echo "update-env.sh: $*" >&2
  exit 1
}

# The last value a file gives a name, as docker compose reads it (a later line overrides an earlier one).
value_in() { # value_in <file> <name>
  local line
  line=$(grep "^$2=" "$1" | tail -n 1 || true)
  printf '%s' "${line#*=}"
}

# Gives <name> the value of the environment variable NEW_VALUE: every line of <name> is replaced, or one is added.
# The value goes to awk through the environment, never on a command line; the file keeps its permissions.
set_value() { # NEW_VALUE=<value> set_value <name>
  local copy
  copy=$(mktemp "$ENV_FILE.XXXXXX")
  NAME="$1" awk '
    index($0, ENVIRON["NAME"] "=") == 1 { print ENVIRON["NAME"] "=" ENVIRON["NEW_VALUE"]; found = 1; next }
    { print }
    END { if (!found) print ENVIRON["NAME"] "=" ENVIRON["NEW_VALUE"] }
  ' "$ENV_FILE" > "$copy"
  cat "$copy" > "$ENV_FILE"
  rm -f "$copy"
}

# Gives <name> the value, unless it has one already. A shell function, so the key appears on no process's command line.
add_key_if_missing() { # add_key_if_missing <name> <value>
  [[ -z "$(value_in "$ENV_FILE" "$1")" ]] || return 0
  NEW_VALUE="$2" set_value "$1"
  echo "update-env.sh: $1 added with a new random value"
}

# Gives <name> .env.example's value, unless it has one already; for names, never for secrets.
add_example_if_missing() { # add_example_if_missing <name>
  local example
  [[ -z "$(value_in "$ENV_FILE" "$1")" ]] || return 0
  example=$(value_in "$EXAMPLE_FILE" "$1")
  [[ -n "$example" ]] || fail "$EXAMPLE_FILE gives $1 no value"
  NEW_VALUE="$example" set_value "$1"
  echo "update-env.sh: $1 added ($example)"
}

[[ -f "$ENV_FILE" ]] || fail "$ENV_FILE is missing; copy $EXAMPLE_FILE (README, Run it)"
umask 077

admin=$(value_in "$ENV_FILE" POSTGRES_ADMIN_USERNAME)
if [[ -z "$admin" ]]; then
  admin=$(value_in "$ENV_FILE" ACCOUNT_DB_USERNAME)
  [[ -n "$admin" ]] || fail "neither POSTGRES_ADMIN_USERNAME nor ACCOUNT_DB_USERNAME has a value in $ENV_FILE"
  NEW_VALUE="$admin" set_value POSTGRES_ADMIN_USERNAME
  echo "update-env.sh: POSTGRES_ADMIN_USERNAME added, the user the services shared ($admin)"
fi
if [[ -z "$(value_in "$ENV_FILE" POSTGRES_ADMIN_PASSWORD)" ]]; then
  shared_password=$(value_in "$ENV_FILE" ACCOUNT_DB_PASSWORD)
  if [[ -n "$shared_password" ]]; then
    NEW_VALUE="$shared_password" set_value POSTGRES_ADMIN_PASSWORD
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
  NEW_VALUE="$role" set_value "$role_name"
  NEW_VALUE="$(openssl rand -hex 24)" set_value "$password_name"
  echo "update-env.sh: $role_name ${current:-(empty)} -> $role; $password_name has a new random value"
done
add_key_if_missing AML_PII_KEYS "1:$(openssl rand -base64 32)"
add_key_if_missing AML_IBAN_INDEX_KEY "$(openssl rand -base64 32)"
add_key_if_missing ITGC_PII_KEYS "1:$(openssl rand -base64 32)"
add_key_if_missing AUDIT_SUBJECT_INDEX_KEY "$(openssl rand -base64 32)"
add_key_if_missing COREBANK_AML_USER_PASSWORD "$(openssl rand -hex 24)"
add_example_if_missing ITGC_DB_NAME
add_key_if_missing COREBANK_ITGC_USER_PASSWORD "$(openssl rand -hex 24)"
add_key_if_missing COREBANK_INFOSEC_USER_PASSWORD "$(openssl rand -hex 24)"
add_key_if_missing KAFKA_ITGC_CONTROLS_PASSWORD "$(openssl rand -hex 24)"
add_key_if_missing ITGC_CONTROLS_CLIENT_SECRET "$(openssl rand -hex 24)"
add_key_if_missing AUDIT_SERVICE_CLIENT_SECRET "$(openssl rand -hex 24)"
add_key_if_missing KAFKA_GATEWAY_PASSWORD "$(openssl rand -hex 24)"
echo "update-env.sh: done; scripts/update-stack.sh brings the running stack to it"
