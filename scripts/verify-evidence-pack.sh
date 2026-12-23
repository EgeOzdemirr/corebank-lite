#!/usr/bin/env bash
# Checks an evidence pack (ADR-0034): every file against the manifest, and the manifest against the digest the audit
# trail recorded when the pack was made. A pack can be checked by whoever holds it, without the service that made it.
#
# Usage: scripts/verify-evidence-pack.sh <pack.zip> [<SHA-256 of the manifest, from the audit trail>]
#
# Without the digest the script reads it from the audit trail itself, as the demo auditor (auditor1): it then needs
# COREBANK_DEMO_USER_PASSWORD (it is in .env), and GATEWAY_URL and KEYCLOAK_URL if they differ from the defaults. It
# also has the audit chain verified, because a digest in a broken chain proves nothing.
# Needs unzip and jq. Exit code 0 only if everything matches. Prints file names, ids and digests only.
set -euo pipefail

readonly MANIFEST=manifest.json
readonly SUMS=SHA256SUMS
readonly DIGEST_FORMAT='^[0-9a-f]{64}$'
readonly AUDIT_EVENT_TYPE=AmlEvidencePackGenerated
readonly AUDIT_PAGE_SIZE=100

if [[ $# -lt 1 || $# -gt 2 ]]; then
  echo "usage: $0 <pack.zip> [<SHA-256 of the manifest, from the audit trail>]" >&2
  exit 2
fi
readonly PACK="$1"

mismatch() {
  echo "MISMATCH: $*" >&2
  exit 1
}

sha256_of() {
  if command -v sha256sum >/dev/null; then
    sha256sum <"$1" | cut -d ' ' -f 1
  else
    shasum -a 256 <"$1" | cut -d ' ' -f 1
  fi
}

# get <token> <path>: an answer of the audit API
get() {
  curl --silent --fail --max-time "$REQUEST_TIMEOUT_SECONDS" --header "Authorization: Bearer $1" "$GATEWAY_URL$2" \
    || fail "GET $2 through the gateway at $GATEWAY_URL failed"
}

# audited_digest <case id>: the digest the audit trail holds for the case's pack. The trail is read newest first.
audited_digest() {
  local auditor_token page=0 answer digests
  # A failure inside $(...) does not end the script by itself.
  auditor_token=$(token auditor1) || exit 1
  [[ "$(get "$auditor_token" /audit/verify | jq --raw-output .status)" == VALID ]] \
    || mismatch "the audit chain is broken, so its digest proves nothing"
  while :; do
    answer=$(get "$auditor_token" "/audit/records?eventType=$AUDIT_EVENT_TYPE&size=$AUDIT_PAGE_SIZE&page=$page") || exit 1
    digests=$(jq --raw-output --arg case "$1" \
      '.records[].message | select(.payload.caseId == $case) | .payload.manifestSha256' <<<"$answer")
    [[ -z "$digests" ]] || break
    page=$((page + 1))
    ((page * AUDIT_PAGE_SIZE < $(jq .totalRecords <<<"$answer"))) || mismatch "the audit trail has no evidence pack of case $1"
  done
  echo "$digests"
}

[[ -f "$PACK" ]] || mismatch "$PACK does not exist"
directory=$(mktemp -d)
trap 'rm -rf "$directory"' EXIT

# The names are checked before anything is unpacked: plain file names only, so nothing is written elsewhere.
names=$(unzip -Z1 "$PACK") || mismatch "$PACK is not a readable ZIP file"
while read -r name; do
  [[ "$name" =~ ^[A-Za-z0-9][A-Za-z0-9._-]*$ ]] || mismatch "the pack has an entry that is not a plain file name"
done <<<"$names"
[[ -z "$(sort <<<"$names" | uniq -d)" ]] || mismatch "the pack has two files of one name"
unzip -q "$PACK" -d "$directory" || mismatch "$PACK is damaged"
[[ -f "$directory/$MANIFEST" ]] || mismatch "the pack has no $MANIFEST"

listed=$(jq --raw-output '.files[] | "\(.sha256) \(.size) \(.path)"' "$directory/$MANIFEST") \
  || mismatch "$MANIFEST is not readable"
expected_names=$(printf '%s\n' "$(cut -d ' ' -f 3- <<<"$listed")" "$MANIFEST" "$SUMS" | sort)
[[ "$(sort <<<"$names")" == "$expected_names" ]] || mismatch "the pack's files are not those $MANIFEST lists"
while read -r digest size name; do
  [[ "$(sha256_of "$directory/$name")" == "$digest" ]] || mismatch "$name is not the file $MANIFEST describes"
  [[ "$(($(wc -c <"$directory/$name")))" == "$size" ]] || mismatch "$name does not have the size in $MANIFEST"
  echo "ok        $name"
done <<<"$listed"

case_id=$(jq --raw-output .caseId "$directory/$MANIFEST")
if [[ $# -eq 2 ]]; then
  recorded="$2"
else
  # shellcheck source=scripts/demo-client.sh
  source "$(dirname "$0")/demo-client.sh"
  recorded=$(audited_digest "$case_id")
fi
[[ "$recorded" =~ $DIGEST_FORMAT ]] || mismatch "the digest to compare with is not a SHA-256"
[[ "$(sha256_of "$directory/$MANIFEST")" == "$recorded" ]] \
  || mismatch "$MANIFEST is not the one the audit trail recorded for case $case_id"
echo "ok        $MANIFEST is the one recorded: $recorded"
echo "The pack of case $case_id is complete and unchanged."
