#!/usr/bin/env bash
# Brings the compose stack to this working tree's revision and keeps its data volumes (README, "Update after git pull").
# CI's smoke and upgrade tests update with this script too, so the tested way is the documented one. In this order:
#   1. with --with-env, update-env.sh adds what this revision's .env needs;
#   2. every image is built while the old containers still run: a failed build leaves the running system alone;
#   3. everything stops, aml-monitor before Kafka. Recreating alone stops Kafka under detection, which can leave a
#      transaction open for good (ADR-0028);
#   4. every container is made anew, because Compose 2.38 keeps one whose image alone changed (ADR-0024). Evidence packs
#      name the commit in COREBANK_REVISION (ADR-0034).
# Right for a first start as well. Returns once everything is healthy.
#
# Usage: scripts/update-stack.sh [--with-env]
set -euo pipefail
cd "$(dirname "$0")/.."

readonly WAIT_SECONDS=600

usage() {
  echo "usage: scripts/update-stack.sh [--with-env]" >&2
  exit 2
}

with_env=false
case $# in
  0) ;;
  1) if [[ "$1" == --with-env ]]; then with_env=true; else usage; fi ;;
  *) usage ;;
esac

[[ -f .env ]] || { echo "update-stack.sh: .env is missing; copy .env.example (README, Run it)" >&2; exit 1; }
COREBANK_REVISION=$(git describe --always --dirty --abbrev=40 --exclude='*')
export COREBANK_REVISION

if [[ "$with_env" == true ]]; then
  scripts/update-env.sh
fi
docker compose build
docker compose stop
docker compose up --detach --force-recreate --wait --wait-timeout "$WAIT_SECONDS"
echo "update-stack.sh: the stack runs revision $COREBANK_REVISION"
