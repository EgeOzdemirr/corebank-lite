#!/usr/bin/env bash
# Upgrades a running system the way a developer does after "git pull": starts the given earlier revision with docker
# compose and loads its demo data, then checks out the revision this script was started from and runs its
# compose-smoke.sh over the running containers, which updates them with README's update command
# ("docker compose up -d --build --force-recreate --wait") and checks everything, including that every container runs
# the image just built. A container compose leaves running although what configures it changed fails here, as Kafka did
# after the ACLs came (a changed bind-mounted script). Both revisions run in this working tree: compose recreates a
# container whose bind mount comes from another directory, so a second checkout would hide exactly such a fault.
#
# Usage: compose-upgrade-smoke.sh <earlier revision>. Needs a clean working tree (it checks out the earlier revision
# and back), a complete .env, and what compose-smoke.sh needs. Leaves the containers running, like compose-smoke.sh.
set -euo pipefail

readonly WAIT_SECONDS=600
# Where this script was started: the branch to return to at the end (a commit when detached, as in CI) and its commit.
start_ref=""
start_commit=""

main() {
  local base="${1:?usage: compose-upgrade-smoke.sh <earlier revision>}"
  cd "$(dirname "$0")/.."
  if ! git diff --quiet || ! git diff --cached --quiet; then
    fail "the working tree has changes; this script checks out $base in it, so commit or stash them first"
  fi
  start_ref=$(git symbolic-ref --quiet --short HEAD || git rev-parse HEAD)
  start_commit=$(git rev-parse HEAD)
  trap 'git checkout --quiet "$start_ref"' EXIT
  docker compose version

  git checkout --quiet --detach "$base"
  docker compose up --detach --build --wait --wait-timeout "$WAIT_SECONDS" || fail "the earlier revision did not start"
  echo "ok: the earlier revision runs ($(git rev-parse HEAD))"
  if grep -qx demo-data <<< "$(docker compose --profile demo config --services)"; then
    docker compose --profile demo run --rm demo-data > /dev/null || fail "the earlier revision's demo data did not load"
    echo "ok: the earlier revision's demo data is loaded"
  fi
  show_images

  # The commit, not the branch: a branch may have moved meanwhile, and CI starts on a detached merge commit.
  git checkout --quiet --detach "$start_commit"
  [[ "$(git rev-parse HEAD)" == "$start_commit" ]] || fail "could not check out $start_commit again"
  echo "upgrading to $start_commit with compose-smoke.sh"
  scripts/compose-smoke.sh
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
