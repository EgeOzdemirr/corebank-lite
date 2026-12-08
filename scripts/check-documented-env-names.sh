#!/usr/bin/env bash
# The documentation may only name configuration that exists. A wrong variable name in a guide or an ADR is followed
# by whoever sets up the system next, and the service then starts without the setting (ADR-0021 once named
# AUDIT_PAYLOAD_KEYS, which never existed). Checked in every Markdown file git tracks:
#   1. every name in backticks that looks like a constant or variable (UPPER_SNAKE_CASE) appears somewhere outside
#      the documentation: in code, configuration or a test;
#   2. such a name with a configuration suffix (_KEYS, _PASSWORD, _URL, _PORT, ...) is defined where configuration is
#      defined: .env.example, docker compose, an application.yml, a CI workflow, the end-to-end environment, infra/ or
#      a Dockerfile;
#   3. every command that appends to .env first checks that the key has no value yet (grep -q ... || echo ... >> .env),
#      so running it twice never adds a second key or replaces a key that encrypts data.
# Names that belong to other tools (Spring Boot's own variables, SpotBugs patterns) are listed with their reason in
# scripts/documented-external-names.txt. Runs on Linux and on macOS's bash 3.2: no mapfile, no associative arrays.
set -euo pipefail

# An assignment stops the script when git fails; `cd "$(git ...)"` alone would go on and report success.
repository_root="$(git rev-parse --show-toplevel)"
cd "$repository_root"

readonly THIS_SCRIPT="scripts/check-documented-env-names.sh"
readonly EXTERNAL_NAMES_FILE="scripts/documented-external-names.txt"
# Backticks here are Markdown's, not command substitution (SC2016).
# shellcheck disable=SC2016
readonly NAME_IN_BACKTICKS='`[A-Z][A-Z0-9]*(_[A-Z0-9]+)+(=[^`]*)?`'
readonly CONFIGURATION_SUFFIXES="KEY|KEYS|PASSWORD|SECRET|USERNAME|URL|URI|ENDPOINT|HOST|HOSTNAME|PORT|ADDRESS|MS"
readonly MORE_CONFIGURATION_SUFFIXES="CRON|FOR|PROBABILITY|RETENTION|SERVERS|REALM|CLIENT_ID|DB_NAME"
readonly CONFIGURATION_SUFFIX="_(${CONFIGURATION_SUFFIXES}|${MORE_CONFIGURATION_SUFFIXES})\$"
readonly APPEND_TO_ENV='>>[[:space:]]*\.env([[:space:]]|$)'
readonly KEY_HAS_NO_VALUE_YET='grep -q "\^[A-Z][A-Z0-9_]*=\.?" \.env'
readonly APPEND_KEY='echo "[A-Z][A-Z0-9_]*=[^"]*" >> \.env'
readonly GUARDED_APPEND="^[[:space:]]*${KEY_HAS_NO_VALUE_YET} \\|\\| ${APPEND_KEY}[[:space:]]*\$"
readonly GUARDED_APPEND_EXAMPLE='grep -q "^NAME=." .env || echo "NAME=..." >> .env'
readonly CONFIGURATION_SOURCES=(
  ':(glob).env.example'
  ':(glob)docker-compose*.yml'
  ':(glob)**/application*.yml'
  ':(glob)**/application*.properties'
  ':(glob).github/workflows/*.yml'
  ':(glob)e2e-tests/**'
  ':(glob)infra/**'
  ':(glob)**/Dockerfile'
  ':(glob)frontend/panel/docker/**'
  ':(glob)frontend/panel/nginx/**'
  ':(glob)frontend/panel/dev/**'
)

problems=0

report() {
  echo "$*"
  problems=$((problems + 1))
}

is_external() {
  grep -qE "^$1([[:space:]]|$)" "$EXTERNAL_NAMES_FILE"
}

# This script and its list name wrong and external names themselves, so they never count as a definition.
appears_outside_documentation() {
  git grep -qw -e "$1" -- . ':(exclude,glob)**/*.md' ":(exclude)$THIS_SCRIPT" ":(exclude)$EXTERNAL_NAMES_FILE"
}

is_defined_as_configuration() {
  git grep -qw -e "$1" -- "${CONFIGURATION_SOURCES[@]}"
}

documented_names() {
  # shellcheck disable=SC2016
  git ls-files -z '*.md' | xargs -0 grep -ohE "$NAME_IN_BACKTICKS" | sed -E 's/^`//; s/[=`].*$//' | sort -u
}

where_documented() {
  git ls-files -z '*.md' | xargs -0 grep -nwE "\`$1(=[^\`]*)?\`" | cut -d: -f1,2 | paste -sd ' ' -
}

for name in $(documented_names); do
  if is_external "$name"; then
    continue
  fi
  if ! appears_outside_documentation "$name"; then
    report "$(where_documented "$name"): \`$name\` appears nowhere outside the documentation"
  elif [[ "$name" =~ $CONFIGURATION_SUFFIX ]] && ! is_defined_as_configuration "$name"; then
    report "$(where_documented "$name"): \`$name\` is not defined in .env.example, compose, application.yml," \
      "CI, e2e or infra"
  fi
done

while IFS= read -r line; do
  location="${line%%:*}:$(echo "$line" | cut -d: -f2)"
  command="$(echo "$line" | cut -d: -f3-)"
  if ! [[ "$command" =~ $GUARDED_APPEND ]]; then
    report "$location: appends to .env without checking first; use $GUARDED_APPEND_EXAMPLE"
  fi
done < <(git ls-files -z '*.md' | xargs -0 grep -nE -- "$APPEND_TO_ENV" || true)

if ((problems > 0)); then
  echo "$problems problem(s) in the documentation's configuration names" >&2
  exit 1
fi
echo "Documented configuration names: all defined"
