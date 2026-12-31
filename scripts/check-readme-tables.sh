#!/usr/bin/env bash
# README.md and README.tr.md repeat three results that others produce: how well the monitoring rules do and what they
# miss (docs/aml-evaluation.md, which LabelledEvaluationTest keeps equal to its measurement), and what each IT control
# says without P1 (EXPECTED_CONTROLS in scripts/p4-standalone.sh, which every run compares). This checks that both
# READMEs still say the same: the numbers and codes, not the words around them.
set -euo pipefail
cd "$(dirname "$0")/.."

readonly EVALUATION=docs/aml-evaluation.md
readonly STANDALONE=scripts/p4-standalone.sh

fail() {
  echo "check-readme-tables.sh: $*" >&2
  exit 1
}

# The table after the line that starts with <text>, its columns <numbers> only, one row per line.
measured() { # measured <text> <numbers...>
  local text="$1"
  shift
  awk -F ' *[|] *' -v text="$text" -v columns="$*" '
    index($0, text) == 1 { wanted = 1; next }
    wanted && /^[|]/ { inside = 1; if (++row > 2) print_columns(); next }
    inside { exit }
    function print_columns(  count, i, names, line) {
      count = split(columns, names, " ")
      for (i = 1; i <= count; i++) line = line (i > 1 ? " " : "") $(names[i] + 1)
      print line
    }
  ' "$EVALUATION"
}

# README rows whose column <number> is a rule, with that column and the later ones. A decimal comma is a decimal point.
readme_rows() { # readme_rows <file> <number of the rule's column> <columns in the table>
  awk -F ' *[|] *' -v rule="$2" -v columns="$3" '
    /^[|]/ && NF == columns + 2 && $(rule + 1) ~ /^R[0-9]+$/ {
      line = $(rule + 1)
      for (i = rule + 1; i <= columns; i++) if (rule > 1 || i > 2) line = line " " $(i + 1)
      print line
    }
  ' "$1" | tr ',' '.'
}

readme_controls() { # readme_controls <file>: "<control> <outcome> <reason>"
  awk -F ' *[|] *' '/^[|] ITGC-[A-Z]+-[0-9]+ [|]/ { gsub(/`/, ""); print $2, $3, $4 }' "$1"
}

expected_controls() {
  sed -n '/^readonly EXPECTED_CONTROLS=/,/"$/p' "$STANDALONE" | tr -d '"' | awk '/^ITGC-/ { print $1, $2, $3 }'
}

same() { # same <what> <source> <expected> <file> <actual>
  [[ -n "$3" ]] || fail "$2 has no $1"
  diff <(echo "$3") <(echo "$5") >&2 || fail "$4 and $2 differ in $1 (< $2, > $4)"
}

rules="$(measured 'All five seeds together (each' 1 2 3 7 10 11 13)"
blind_spots="$(measured "## Known blind spots" 2 3 4 5)"
controls="$(expected_controls)"
for readme in README.md README.tr.md; do
  same "the rules' results" "$EVALUATION" "$rules" "$readme" "$(readme_rows "$readme" 1 8)"
  same "the blind spots" "$EVALUATION" "$blind_spots" "$readme" "$(readme_rows "$readme" 2 5)"
  same "the expected results of the controls" "$STANDALONE" "$controls" "$readme" "$(readme_controls "$readme")"
done
echo "README tables: $(wc -l <<< "$rules" | tr -d ' ') rules, $(wc -l <<< "$blind_spots" | tr -d ' ') blind spots and" \
  "$(wc -l <<< "$controls" | tr -d ' ') controls as measured, in both languages"
