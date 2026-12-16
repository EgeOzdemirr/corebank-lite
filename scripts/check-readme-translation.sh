#!/usr/bin/env bash
# README.tr.md is the Turkish translation of README.md, and every pull request that changes one changes the other
# (CLAUDE.md). This checks that both have the same structure of headings: the same number, at the same levels, in the
# same order. Lines inside fenced code blocks are not headings (a shell comment starts with # too).
set -euo pipefail
cd "$(dirname "$0")/.."

readonly ENGLISH=README.md
readonly TURKISH=README.tr.md

heading_levels() { # heading_levels <file>: one line per heading, "<level> <line number>: <text>"
  awk '
    /^(```|~~~)/ { fenced = !fenced; next }
    !fenced && /^#{1,6} / {
      match($0, /^#+/)
      print RLENGTH " " FNR ": " substr($0, RLENGTH + 2)
    }
  ' "$1"
}

[[ -f "$TURKISH" ]] || { echo "check-readme-translation.sh: $TURKISH is missing" >&2; exit 1; }

english_levels="$(heading_levels "$ENGLISH" | cut -d' ' -f1)"
turkish_levels="$(heading_levels "$TURKISH" | cut -d' ' -f1)"
if [[ "$english_levels" != "$turkish_levels" ]]; then
  echo "check-readme-translation.sh: $ENGLISH and $TURKISH differ in their headings (level, line: text):" >&2
  diff <(heading_levels "$ENGLISH") <(heading_levels "$TURKISH") >&2 || true
  exit 1
fi
echo "README headings: $(echo "$english_levels" | wc -l | tr -d ' ') in both, at the same levels"
