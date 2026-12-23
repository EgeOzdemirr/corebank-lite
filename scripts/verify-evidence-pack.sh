#!/usr/bin/env bash
# Checks an evidence pack (ADR-0034): every file against the manifest, and the manifest against the digest the audit
# trail recorded when the pack was made. A pack can be checked by whoever holds it, without the service that made it,
# and for good: the notes and parties in it are encrypted, and destroying their keys changes no byte of the pack.
#
# Usage: scripts/verify-evidence-pack.sh [--open notes|parties] <pack.zip> [<SHA-256 of the manifest, from the audit trail>]
#
# --open also decrypts one of the two encrypted files and prints it, once everything has been checked. Each has a key of
# its own. The key comes from EVIDENCE_PACK_KEY or, if that is empty, from aml-monitor, which leaves a record in the
# audit trail: the notes' key as the demo auditor (auditor1), who needs nobody of the AML staff for it, the parties' key
# as the demo supervisor (amlsupervisor1), which needs COREBANK_AML_USER_PASSWORD too. The key is never written to a file
# or a command line.
#
# Without the digest the script reads it from the audit trail itself, as the demo auditor (auditor1): it then needs
# COREBANK_DEMO_USER_PASSWORD (it is in .env), and GATEWAY_URL and KEYCLOAK_URL if they differ from the defaults. It
# also has the audit chain verified, because a digest in a broken chain proves nothing.
# Needs unzip and jq, and openssl to open. Without --open it prints file names, ids and digests only. Exit code 0 only if
# everything matches (and was opened, with --open); 3 if everything matches but there is no key any more, or nothing to open.
set -euo pipefail

readonly MANIFEST=manifest.json
readonly SUMS=SHA256SUMS
readonly DIGEST_FORMAT='^[0-9a-f]{64}$'
readonly AUDIT_EVENT_TYPE=AmlEvidencePackGenerated
readonly AUDIT_PAGE_SIZE=100

readonly NOT_OPENED=3
readonly NOTES=notes
readonly PARTIES=parties
readonly KEY_NOT_KEPT=EVIDENCE_KEY_NOT_KEPT
readonly KEY_FORMAT='^[0-9a-f]{64}$'

part=
if [[ "${1:-}" == --open ]]; then
  part="${2:-}"
  [[ "$part" == "$NOTES" || "$part" == "$PARTIES" ]] || set --
  shift "$(($# < 2 ? $# : 2))"
fi
if [[ $# -lt 1 || $# -gt 2 ]]; then
  echo "usage: $0 [--open $NOTES|$PARTIES] <pack.zip> [<SHA-256 of the manifest, from the audit trail>]" >&2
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

use_gateway() {
  # shellcheck source=scripts/demo-client.sh
  [[ -n "${GATEWAY_READY:-}" ]] || source "$(dirname "$0")/demo-client.sh"
  GATEWAY_READY=true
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

# kept_key <case id>: the key of the part to open, or nothing if it is not kept any more
kept_key() {
  local reader_token reason answer
  if [[ "$part" == "$NOTES" ]]; then
    reader_token=$(token auditor1) || exit 1
    reason=AUDIT_SAMPLING
  else
    reader_token=$(token amlsupervisor1 "${COREBANK_AML_USER_PASSWORD:-}") || exit 1
    reason=DECISION_REVIEW
  fi
  if answer=$(post "$reader_token" "/api/v1/aml/cases/$1/evidence-$part-key-reveals" "verify-evidence-pack-$$" "" \
    "{\"reasonCode\":\"$reason\"}" 2>&1); then
    jq --raw-output .key <<<"$answer"
  elif [[ "$answer" != *"$KEY_NOT_KEPT"* ]]; then
    fail "aml-monitor gave no key: $answer"
  fi
}

# open_part <case id>: decrypts the file the manifest names for the part. The first packs with encrypted parts had one
# file for both, whose key opens names and IBANs: it is opened as the parties.
open_part() {
  local key="${EVIDENCE_PACK_KEY:-}" file cipher iterations
  read -r file cipher iterations < <(jq --raw-output --arg part "$part" \
    '.encryption // [] | if type == "array" then .[] else . + {part: "PARTIES"} end
      | select(.part == ($part | ascii_upcase)) | "\(.file) \(.cipher) \(.iterations)"' "$directory/$MANIFEST") || {
    echo "The pack is older than this part: it has no encrypted $part of its own (--open $PARTIES opens both, if any)." >&2
    exit "$NOT_OPENED"
  }
  if [[ -z "$key" ]]; then
    use_gateway
    key=$(kept_key "$1") || exit 1
  fi
  if [[ -z "$key" ]]; then
    echo "The $part cannot be read any more: their key is not kept." >&2
    exit "$NOT_OPENED"
  fi
  [[ "$key" =~ $KEY_FORMAT ]] || mismatch "the key is not 64 hexadecimal digits"
  EVIDENCE_PACK_KEY=$key openssl enc -d "-$cipher" -pbkdf2 -md sha256 -iter "$iterations" -in "$directory/$file" \
    -pass env:EVIDENCE_PACK_KEY 2>/dev/null | jq . 2>/dev/null || mismatch "the key does not open $file"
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
  use_gateway
  recorded=$(audited_digest "$case_id")
fi
[[ "$recorded" =~ $DIGEST_FORMAT ]] || mismatch "the digest to compare with is not a SHA-256"
[[ "$(sha256_of "$directory/$MANIFEST")" == "$recorded" ]] \
  || mismatch "$MANIFEST is not the one the audit trail recorded for case $case_id"
echo "ok        $MANIFEST is the one recorded: $recorded"
echo "The pack of case $case_id is complete and unchanged."
if [[ -n "$part" ]]; then
  open_part "$case_id"
fi
