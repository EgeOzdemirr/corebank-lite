#!/usr/bin/env bash
# Makes a complete .env from .env.example: a random value for every key and password the example leaves empty. A .env
# that exists is never replaced: it only gets what it lacks (scripts/update-env.sh). So it can run again at any time.
#
# Keep the file: data encrypted with a lost key cannot be read again (ADR-0014). Only its owner may read it, git ignores
# it, and this script prints no value of a password or a key. Needs openssl.
set -euo pipefail
cd "$(dirname "$0")/.."
# shellcheck source=scripts/env-file.sh
source scripts/env-file.sh

if [[ -e .env ]]; then
  exec scripts/update-env.sh
fi

umask 077
# Filled under another name first: a run that is interrupted leaves no half-made .env behind.
unfinished=$(mktemp .env.XXXXXX)
trap 'rm -f "$unfinished"' EXIT
cat "$EXAMPLE_FILE" > "$unfinished"
added=$(add_missing_keys "$unfinished")
mv "$unfinished" .env
echo "create-env.sh: .env created, with $(wc -l <<< "$added" | tr -d ' ') new random keys and passwords"
