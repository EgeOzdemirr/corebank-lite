#!/usr/bin/env bash
# Upgrades a running system the way a developer does after "git pull": starts the given earlier revision with docker
# compose and loads its demo data, then checks out the revision this script was started from and runs its
# compose-smoke.sh over the running containers, which updates them with "docker compose up -d --build --wait" and
# checks everything. A container compose leaves running although what configures it changed fails here, as Kafka did
# after the ACLs came (a changed bind-mounted script). Both revisions run in this working tree: compose recreates a
# container whose bind mount comes from another directory, so a second checkout would hide exactly such a fault.
#
# Usage: compose-upgrade-smoke.sh <earlier revision>. Needs a clean working tree (it checks out the earlier revision
# and back), a complete .env, and what compose-smoke.sh needs. Leaves the containers running, like compose-smoke.sh.
set -euo pipefail

readonly WAIT_SECONDS=600
# The branch or commit this script was started on; set before the first checkout.
current=""

main() {
  local base="${1:?usage: compose-upgrade-smoke.sh <earlier revision>}"
  cd "$(dirname "$0")/.."
  if ! git diff --quiet || ! git diff --cached --quiet; then
    fail "the working tree has changes; this script checks out $base in it, so commit or stash them first"
  fi
  current=$(git symbolic-ref --quiet --short HEAD || git rev-parse HEAD)
  # Back to where it started, also when a step fails.
  trap 'git checkout --quiet "$current"' EXIT

  git checkout --quiet --detach "$base"
  docker compose up --detach --build --wait --wait-timeout "$WAIT_SECONDS" || fail "the earlier revision did not start"
  echo "ok: the earlier revision runs ($(git rev-parse --short HEAD))"
  if grep -qx demo-data <<< "$(docker compose --profile demo config --services)"; then
    docker compose --profile demo run --rm demo-data > /dev/null || fail "the earlier revision's demo data did not load"
    echo "ok: the earlier revision's demo data is loaded"
  fi

  git checkout --quiet "$current"
  echo "upgrading to $(git rev-parse --short HEAD) with compose-smoke.sh"
  scripts/compose-smoke.sh
}

fail() {
  echo "FAILED: $*" >&2
  exit 1
}

# The checkout replaces this file while it runs; bash has read all of main() before the first checkout.
main "$@"
