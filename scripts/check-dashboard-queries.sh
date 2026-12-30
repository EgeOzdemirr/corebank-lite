#!/usr/bin/env bash
# Runs every query of a Grafana dashboard against a Prometheus that scrapes the real services, and fails if one has no
# answer (ADR-0018). The metrics the dashboard reads exist from the start, at zero if nothing happened yet: an empty
# answer always means that the query, or a label in it, is wrong. Needs curl and jq. compose-smoke.sh runs it.
#
# Usage: check-dashboard-queries.sh <dashboard.json> <Prometheus URL>
set -euo pipefail

readonly DASHBOARD=$1
readonly PROMETHEUS_URL=$2
readonly REQUEST_TIMEOUT_SECONDS=5
# Two scrapes (15 s each), which increase() needs, and the metrics of jobs that run every minute.
readonly WAIT_SECONDS=120
# A query that looks back as far as this has no answer from a system that has just started. The labels and metrics it
# reads are the same when it looks back less.
readonly LOOK_BACK='offset 10m'
readonly SHORT_LOOK_BACK='offset 30s'

fail() {
  echo "FAILED: $*" >&2
  exit 1
}

answer_to() {
  curl --silent --show-error --max-time "$REQUEST_TIMEOUT_SECONDS" --data-urlencode "query=$1" \
    "$PROMETHEUS_URL/api/v1/query"
}

queries=$(jq --raw-output '.. | .expr? // empty' "$DASHBOARD")
[[ -n "$queries" ]] || fail "no query in $DASHBOARD"

deadline=$((SECONDS + WAIT_SECONDS))
count=0
while IFS= read -r query; do
  until answer=$(answer_to "${query//$LOOK_BACK/$SHORT_LOOK_BACK}") \
      && jq --exit-status '.status == "success" and (.data.result | length > 0)' <<< "$answer" > /dev/null; do
    ((SECONDS < deadline)) || fail "no answer to a query of $DASHBOARD: $query"$'\n'"Prometheus: $answer"
    sleep 2
  done
  count=$((count + 1))
done <<< "$queries"
echo "$count queries of $DASHBOARD have an answer"
