#!/usr/bin/env bash
# The draft table of controls, COBIT 2019 and BDDK (docs/control-mapping.md) stands in README.md and README.tr.md. This
# checks what goes stale unseen: every ITGC control in the code has its row in all three files, both tables name the same
# objectives, articles and dates row by row, and no row lacks one of them. Whether a mapping is right, only a reader says.
set -euo pipefail
cd "$(dirname "$0")/.."

readonly ENGLISH=README.md
readonly TURKISH=README.tr.md
readonly DETAILS=docs/control-mapping.md
readonly CONTROLS=services/itgc-controls/src/main/java
readonly OBJECTIVE='(EDM|APO|BAI|DSS|MEA)[0-9]{2}'
readonly ARTICLE='\[[^]]+\] [0-9]+\('
readonly DAY='[0-9]{4}-[0-9]{2}-[0-9]{2}'

fail() {
  echo "check-control-mapping.sh: $*" >&2
  exit 1
}

# The rows of the table whose second column is "COBIT 2019", as "<control>|<objectives>|<articles>|<in force>|<open>".
rows() { # rows <file>
  awk -F ' *[|] *' '
    /^[|]/ && $3 == "COBIT 2019" { inside = 1; next }
    !/^[|]/ { inside = 0 }
    inside && $2 !~ /^-+$/ { print $2 "|" $3 "|" $4 "|" $5 "|" $6 }
  ' "$1"
}

check_rows() { # check_rows <file> <its words for "not verified">
  local control objectives articles in_force open count=0
  while IFS='|' read -r control objectives articles in_force open; do
    count=$((count + 1))
    [[ "$objectives" =~ ^$OBJECTIVE(,\ $OBJECTIVE)*$ ]] || fail "$1, $control: '$objectives' are no COBIT objectives"
    [[ "$articles" == *"$2"* || "$articles" =~ $ARTICLE ]] || fail "$1, $control: no source and article"
    [[ "$in_force" == *"$2"* || "$in_force" =~ $DAY ]] || fail "$1, $control: no day it is in force since"
    [[ -n "$open" ]] || fail "$1, $control: does not say what it leaves open"
  done < <(rows "$1")
  ((count > 0)) || fail "$1 has no table of controls and COBIT 2019"
}

comparable() { # comparable <file> <its words for "not verified">: what both languages must say alike
  rows "$1" | cut -d'|' -f2-4 | sed "s/$2/not verified/g"
}

check_rows "$ENGLISH" "not verified"
check_rows "$TURKISH" "doğrulanmadı"
diff <(comparable "$ENGLISH" "not verified") <(comparable "$TURKISH" "doğrulanmadı") >&2 \
  || fail "$ENGLISH and $TURKISH name different objectives, articles or dates"

controls=$(grep -rhoE 'ITGC-[A-Z]+-[0-9]+' "$CONTROLS" | sort -u)
[[ -n "$controls" ]] || fail "found no control in $CONTROLS"
for control in $controls; do
  # The READMEs name the controls in other tables too, so only the rows of this one count.
  for file in "$ENGLISH" "$TURKISH"; do
    grep -q "^${control}," <<< "$(rows "$file")" || fail "$file has no row for $control"
  done
  grep -q "^| ${control} " "$DETAILS" || fail "$DETAILS has no row for $control"
done
echo "Control mapping: $(rows "$ENGLISH" | wc -l | tr -d ' ') rows in both READMEs," \
  "$(wc -w <<<"$controls" | tr -d ' ') ITGC controls of the code among them"
