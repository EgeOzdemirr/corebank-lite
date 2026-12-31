# shellcheck shell=bash
# Reading and filling a .env, for create-env.sh and update-env.sh, which source it from the repository's root.
#
# .env.example is the only list of keys: whatever it leaves empty is a secret and gets a random value, in the form its
# name asks for, and every other key gets the example's value. A key that has a value is never touched: data encrypted
# with a replaced key could not be read again (ADR-0014). Prints names, never a value of a password or a key.

readonly EXAMPLE_FILE=.env.example
# Empty in .env.example on purpose: they stay empty until somebody has a value for them.
readonly OPTIONAL_KEYS=" AUDIT_DESTROYED_KEY_IDS GITHUB_ITGC_TOKEN "

# The last value a file gives a name, as docker compose reads it (a later line overrides an earlier one).
value_in() { # value_in <file> <name>
  local line
  line=$(grep "^$2=" "$1" | tail -n 1 || true)
  printf '%s' "${line#*=}"
}

# Gives <name> the value of the environment variable NEW_VALUE: every line of <name> is replaced, or one is added.
# The value goes to awk through the environment, never on a command line; the file keeps its permissions.
set_value() { # NEW_VALUE=<value> set_value <file> <name>
  local copy
  copy=$(mktemp "$1.XXXXXX")
  NAME="$2" awk '
    index($0, ENVIRON["NAME"] "=") == 1 { print ENVIRON["NAME"] "=" ENVIRON["NEW_VALUE"]; found = 1; next }
    { print }
    END { if (!found) print ENVIRON["NAME"] "=" ENVIRON["NEW_VALUE"] }
  ' "$1" > "$copy" || return 1
  cat "$copy" > "$1"
  rm -f "$copy"
}

random_password() {
  openssl rand -hex 24
}

# A new value for a secret, in the form .env.example describes for its kind.
random_value() { # random_value <name>
  local key
  case "$1" in
    *_PII_KEYS)
      key=$(openssl rand -base64 32) || return 1
      echo "1:$key"
      ;;
    *_INDEX_KEY | *_HMAC_KEY) openssl rand -base64 32 ;;
    *_PASSWORD | *_SECRET) random_password ;;
    *)
      echo "$EXAMPLE_FILE leaves $1 empty, and scripts/env-file.sh does not know what kind of value it needs" >&2
      return 1
      ;;
  esac
}

# Gives every key of .env.example that has no value in the file one, and prints a line for each.
add_missing_keys() { # add_missing_keys <file>
  local name value origin
  while IFS= read -r name; do
    [[ -z "$(value_in "$1" "$name")" && "$OPTIONAL_KEYS" != *" $name "* ]] || continue
    value=$(value_in "$EXAMPLE_FILE" "$name")
    origin="$EXAMPLE_FILE's value"
    if [[ -z "$value" ]]; then
      value=$(random_value "$name") || return 1
      origin="a new random value"
    fi
    NEW_VALUE="$value" set_value "$1" "$name" || return 1
    echo "$name added with $origin"
  done < <(sed -n 's/^\([A-Z][A-Z0-9_]*\)=.*/\1/p' "$EXAMPLE_FILE")
}
