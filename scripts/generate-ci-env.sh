#!/usr/bin/env bash
# The .env of a CI run of docker compose (the compose smoke and upgrade jobs and the P4 standalone job): the one a new
# developer gets, with random values that live only as long as the run. Refuses to touch an existing .env. A script of
# its own because the upgrade job runs the earlier revision's under this name.
set -euo pipefail
cd "$(dirname "$0")/.."

[[ ! -e .env ]] || { echo "generate-ci-env.sh: .env exists; it is never changed" >&2; exit 1; }
scripts/create-env.sh
