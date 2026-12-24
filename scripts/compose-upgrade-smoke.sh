#!/usr/bin/env bash
# Upgrades a running system the way a developer does after "git pull": starts the given earlier revision with docker
# compose and loads its demo data, then checks out the revision this script was started from and runs its
# compose-smoke.sh over the running containers, which updates them with README's update commands and checks everything,
# including that every container runs
# the image just built. A container compose leaves running although what configures it changed fails here, as Kafka did
# after the ACLs came (a changed bind-mounted script). Both revisions run in this working tree: compose recreates a
# container whose bind mount comes from another directory, so a second checkout would hide exactly such a fault.
#
# Between the two it runs this revision's scripts/update-env.sh, as README's update says, so a .env of the earlier
# revision's kind is moved first (ADR-0029); afterwards the accounts the earlier revision stored must still be there and
# readable with account-service's own role.
#
# What Kafka held must be there too (kafka-continuity.sh, ADR-0025): events, dead letters, offsets, a pattern begun
# before the update and the sanctions whitelist. At the end Kafka loses its volume, and the whitelist must come back from
# the database (ADR-0031). An earlier revision that kept Kafka's data in the container loses it by the update itself.
#
# Usage: compose-upgrade-smoke.sh <earlier revision>. Needs a clean working tree (it checks out the earlier revision
# and back), a complete .env for the earlier revision, and what compose-smoke.sh needs. Leaves the containers running,
# like compose-smoke.sh.
set -euo pipefail

readonly WAIT_SECONDS=600
readonly KAFKA_VOLUME=kafka-data
# Where this script was started: the branch to return to at the end (a commit when detached, as in CI) and its commit.
start_ref=""
start_commit=""
# This revision's kafka-continuity.sh, which the earlier revision may not have, and what it noted.
continuity=""

main() {
  local base="${1:?usage: compose-upgrade-smoke.sh <earlier revision>}"
  cd "$(dirname "$0")/.."
  if ! git diff --quiet || ! git diff --cached --quiet; then
    fail "the working tree has changes; this script checks out $base in it, so commit or stash them first"
  fi
  start_ref=$(git symbolic-ref --quiet --short HEAD || git rev-parse HEAD)
  start_commit=$(git rev-parse HEAD)
  continuity=$(mktemp -d)
  trap 'git checkout --quiet "$start_ref"; rm -r "$continuity"' EXIT
  cp scripts/kafka-continuity.sh scripts/demo-client.sh "$continuity"
  docker compose version

  git checkout --quiet --detach "$base"
  docker compose up --detach --build --wait --wait-timeout "$WAIT_SECONDS" || fail "the earlier revision did not start"
  echo "ok: the earlier revision runs ($(git rev-parse HEAD))"
  if grep -qx demo-data <<< "$(docker compose --profile demo config --services)"; then
    docker compose --profile demo run --rm demo-data > /dev/null || fail "the earlier revision's demo data did not load"
    echo "ok: the earlier revision's demo data is loaded"
  fi
  show_images
  local accounts_before
  accounts_before=$(account_count_as_administrator)
  echo "ok: the earlier revision stored $accounts_before accounts"
  local kafka_on_volume=false
  if grep -qx "$KAFKA_VOLUME" <<< "$(docker compose config --volumes)"; then kafka_on_volume=true; fi
  kafka_continuity prepare

  # The commit, not the branch: a branch may have moved meanwhile, and CI starts on a detached merge commit.
  git checkout --quiet --detach "$start_commit"
  [[ "$(git rev-parse HEAD)" == "$start_commit" ]] || fail "could not check out $start_commit again"
  scripts/update-env.sh
  echo "upgrading to $start_commit with compose-smoke.sh"
  scripts/compose-smoke.sh
  check_accounts_kept "$accounts_before"
  if [[ "$kafka_on_volume" == true ]]; then
    kafka_continuity kept
    empty_kafka
  else
    echo "the earlier revision kept Kafka's data in its container, so the update emptied Kafka"
  fi
  kafka_continuity emptied
}

kafka_continuity() { # kafka_continuity <prepare, kept or emptied>
  COREBANK_DEMO_USER_PASSWORD=$(env_value COREBANK_DEMO_USER_PASSWORD) \
    COREBANK_AML_USER_PASSWORD=$(env_value COREBANK_AML_USER_PASSWORD) \
    "$continuity/kafka-continuity.sh" "$1" "$continuity/state"
}

# Kafka's volume is lost while the databases keep theirs.
empty_kafka() {
  local volume
  volume=$(docker compose config --format json | jq --raw-output --arg name "$KAFKA_VOLUME" '.volumes[$name].name')
  docker compose down > /dev/null 2>&1
  docker volume rm "$volume" > /dev/null
  docker compose up --detach --wait --wait-timeout "$WAIT_SECONDS" > /dev/null 2>&1 \
    || fail "the system did not start with an empty Kafka"
  echo "ok: the system starts with an empty Kafka"
}

account_count_as_administrator() {
  docker compose exec -T postgres sh -c \
    'psql --no-psqlrc --tuples-only --no-align -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$1" -c "$2"' sh \
    "$(env_value ACCOUNT_DB_NAME)" "SELECT count(*) FROM account"
}

# compose-smoke.sh opens accounts of its own, so there are at least as many as before; read with account-service's role
# over TCP, its password through the environment only.
check_accounts_kept() { # check_accounts_kept <accounts before the update>
  local accounts_after
  accounts_after=$(PGPASSWORD=$(env_value ACCOUNT_DB_PASSWORD) docker compose exec -T -e PGPASSWORD postgres \
    psql --no-psqlrc --tuples-only --no-align -v ON_ERROR_STOP=1 -h 127.0.0.1 -U "$(env_value ACCOUNT_DB_USERNAME)" \
    -d "$(env_value ACCOUNT_DB_NAME)" -c "SELECT count(*) FROM account") \
    || fail "account-service's role cannot read its database after the update"
  ((accounts_after >= $1)) || fail "$1 accounts before the update, $accounts_after after"
  echo "ok: the earlier revision's $1 accounts are still there, read with account-service's own role"
}

# The last value .env gives a name, as docker compose reads it.
env_value() {
  local line
  line=$(grep "^$1=" .env | tail -n 1 || true)
  printf '%s' "${line#*=}"
}

# What each container built from source runs, to compare with the images the update builds.
show_images() {
  local container format
  # Service, image the container runs, and the image compose recorded for it (compared to decide on recreating).
  format='{{index .Config.Labels "com.docker.compose.service"}} {{.Image}}'
  format+=' {{index .Config.Labels "com.docker.compose.image"}}'
  for container in $(docker compose ps --all --quiet); do
    docker inspect --format "$format" "$container"
  done | grep -E '^(kafka|kafka-init|redis|keycloak|panel|[a-z]+-service|gateway) ' | sort
}

fail() {
  echo "FAILED: $*" >&2
  exit 1
}

# The checkout replaces this file while it runs; bash has read all of main() before the first checkout.
main "$@"
