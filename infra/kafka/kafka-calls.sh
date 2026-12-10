#!/usr/bin/env bash
# Runs calls of Kafka's command-line tools side by side, for init-kafka.sh and acls.sh (sourced, not run). Every call
# starts a JVM and logs in over TLS, about one to two seconds, and the set-up needs about twenty of them; one after the
# other they took up to two minutes on a CI runner. Calls that do not depend on each other therefore run in parallel,
# at most KAFKA_PARALLEL_CALLS at a time (each tool may take 256 MB of heap). The output of every call is kept, because
# the tools print their errors on standard output; once all calls have ended, each failed call is reported with its
# cause, and the caller decides how to fail.

readonly KAFKA_PARALLEL_CALLS="${KAFKA_PARALLEL_CALLS:-4}"
calls_directory=$(mktemp -d)
calls_started=0

in_parallel() { # in_parallel <description> <command...>; starts the command once a slot is free
  local description="$1" call
  shift
  while (( $(jobs -rp | wc -l) >= KAFKA_PARALLEL_CALLS )); do
    wait -n || true
  done
  calls_started=$((calls_started + 1))
  call="$calls_directory/$calls_started"
  printf '%s' "$description" > "$call.description"
  (
    if "$@" > "$call.output" 2>&1; then echo 0 > "$call.status"; else echo "$?" > "$call.status"; fi
  ) &
}

# wait_for_calls <script name> [function that explains a failed call's output file]
# Waits for every call started so far and prints one line per failed call; returns 1 if any failed.
wait_for_calls() {
  local script="$1" explain="${2:-}" failed=0 status call
  wait
  for status in "$calls_directory"/*.status; do
    [[ -e "$status" ]] || continue
    [[ "$(< "$status")" == 0 ]] && continue
    call="${status%.status}"
    echo "$script: $(< "$call.description") failed: $(cause_of "$call.output")" >&2
    [[ -z "$explain" ]] || "$explain" "$call.output"
    failed=1
  done
  rm -rf "$calls_directory"
  calls_directory=$(mktemp -d)
  return "$failed"
}

cause_of() { # cause_of <output file>; the first error line, or the end of the output
  grep -m 1 -E 'Exception|Error' "$1" || tail -n 3 "$1"
}
