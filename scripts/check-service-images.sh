#!/usr/bin/env bash
# The services' images come from two Dockerfiles (ADR-0024): docker compose builds the root Dockerfile from source, the
# end-to-end tests build services/<name>/Dockerfile from a jar. This checks that both give a service the same runtime:
# the lines of its own Dockerfile must equal the root's runtime stage followed by the service's stage, apart from the
# stage names and where the jar is copied from.
set -euo pipefail
cd "$(dirname "$0")/.."

readonly ROOT_DOCKERFILE=Dockerfile
readonly RUNTIME_STAGE=runtime

# Instruction lines without comments and blank lines.
instructions() {
  grep -Ev '^[[:space:]]*(#|$)' "$1"
}

# The instruction lines of one stage of the root Dockerfile; its FROM line without the stage name.
stage() {
  instructions "$ROOT_DOCKERFILE" | awk -v name="$1" '
    /^FROM / { inside = ($NF == name); if (inside) { sub(/ AS [^ ]+$/, ""); print }; next }
    inside { print }'
}

without_jar_copy() {
  grep -v '^COPY '
}

failures=0
for service_dockerfile in services/*/Dockerfile; do
  service=$(basename "$(dirname "$service_dockerfile")")
  if ! grep -q "^FROM $RUNTIME_STAGE AS $service\$" "$ROOT_DOCKERFILE"; then
    echo "$ROOT_DOCKERFILE has no stage for $service" >&2
    failures=$((failures + 1))
    continue
  fi
  expected=$(instructions "$service_dockerfile" | without_jar_copy)
  actual=$( { stage "$RUNTIME_STAGE"; stage "$service" | grep -v '^FROM '; } | without_jar_copy)
  if [[ "$expected" != "$actual" ]]; then
    echo "$service: $service_dockerfile and the $ROOT_DOCKERFILE stages $RUNTIME_STAGE + $service differ:" >&2
    diff <(echo "$expected") <(echo "$actual") >&2 || true
    failures=$((failures + 1))
  fi
done

if ((failures > 0)); then
  exit 1
fi
echo "The runtime lines of $ROOT_DOCKERFILE and services/*/Dockerfile are the same."
