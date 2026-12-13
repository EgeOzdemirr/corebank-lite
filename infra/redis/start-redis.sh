#!/bin/sh
# Starts Redis, the idempotency store of transfer-service (ADR-0006) and the gateway's rate limit store (ADR-0015),
# with TLS only and named ACL users:
# - The plaintext port is closed; the certificate comes from infra/tls/generate-dev-certs.sh (the development CA).
# - The default user is disabled, so a connection without a user and password can do nothing.
# - transfer-service's user may run only the commands its Lua scripts need, and only on its own key prefix.
# - The gateway's user likewise: only the rate limiter's script and only the rate limiter's keys.
# - An optional read-only inspector user (no writes, no admin commands) for looking at keys and expiry times.
# - A healthcheck user that may only PING, with a random password made at every start for the container's healthcheck.
# Users and passwords come from the environment (.env); the ACL file holds only SHA-256 hashes of the passwords, and no
# password is printed. Runs as root in the redis image, then hands over to the image's entrypoint, which drops to the
# redis user.
set -eu

TLS_SOURCE="${TLS_SOURCE:-/tls}"
RUN_DIR=/run/redis
ACL_FILE="$RUN_DIR/users.acl"
HEALTHCHECK_PASSWORD_FILE="$RUN_DIR/healthcheck.password"
TRANSFER_SERVICE_KEYS="corebank:transfer-service:idempotency:*"
GATEWAY_KEYS="corebank:gateway:rate-limit:*"
MIN_PASSWORD_LENGTH=16

fail() {
  echo "start-redis: $1" >&2
  exit 1
}

# value_of <variable name>: the variable's value, or empty.
value_of() {
  eval "printf '%s' \"\${$1:-}\""
}

require_username() {
  name="$(value_of "$1")"
  [ -n "$name" ] || fail "$1 is not set (see .env.example)"
  case "$name" in
    *[!A-Za-z0-9_-]*) fail "$1 may contain only letters, digits, '-' and '_'" ;;
    default | healthcheck) fail "$1 must not be '$name', a name this script reserves" ;;
  esac
}

# The message names the variable, never the value.
require_password() {
  password="$(value_of "$1")"
  [ -n "$password" ] || fail "$1 is not set (see .env.example)"
  [ "${#password}" -ge "$MIN_PASSWORD_LENGTH" ] || fail "$1 must be at least $MIN_PASSWORD_LENGTH characters"
}

password_hash() {
  printf '%s' "$(value_of "$1")" | sha256sum | cut -d ' ' -f 1
}

for file in ca.crt redis.crt redis.key; do
  [ -f "$TLS_SOURCE/$file" ] || fail "$TLS_SOURCE/$file is missing; run certs-init (infra/tls/generate-dev-certs.sh)"
done
require_username REDIS_TRANSFER_SERVICE_USERNAME
require_password REDIS_TRANSFER_SERVICE_PASSWORD
require_username REDIS_GATEWAY_USERNAME
require_password REDIS_GATEWAY_PASSWORD
[ "$REDIS_GATEWAY_USERNAME" != "$REDIS_TRANSFER_SERVICE_USERNAME" ] \
  || fail "REDIS_GATEWAY_USERNAME must differ from REDIS_TRANSFER_SERVICE_USERNAME"
if [ -n "${REDIS_INSPECTOR_USERNAME:-}" ]; then
  require_username REDIS_INSPECTOR_USERNAME
  require_password REDIS_INSPECTOR_PASSWORD
  [ "$REDIS_INSPECTOR_USERNAME" != "$REDIS_TRANSFER_SERVICE_USERNAME" ] \
    || fail "REDIS_INSPECTOR_USERNAME must differ from REDIS_TRANSFER_SERVICE_USERNAME"
  [ "$REDIS_INSPECTOR_USERNAME" != "$REDIS_GATEWAY_USERNAME" ] \
    || fail "REDIS_INSPECTOR_USERNAME must differ from REDIS_GATEWAY_USERNAME"
fi

umask 077
mkdir -p "$RUN_DIR/tls"
# The key on the host is readable by its owner only; Redis runs as another user, so it reads a private copy.
cp "$TLS_SOURCE/ca.crt" "$TLS_SOURCE/redis.crt" "$TLS_SOURCE/redis.key" "$RUN_DIR/tls/"
head -c 32 /dev/urandom | od -A n -t x1 | tr -d ' \n' > "$HEALTHCHECK_PASSWORD_FILE"

{
  echo "user default off resetkeys resetchannels -@all"
  echo "user healthcheck on #$(sha256sum < "$HEALTHCHECK_PASSWORD_FILE" | cut -d ' ' -f 1) resetkeys resetchannels" \
    "-@all +ping"
  # Exactly what RedisIdempotencyStore sends: EVALSHA/EVAL of its scripts (which GET, SET and DEL inside), and what
  # the client sends on connecting. No KEYS, SCAN, FLUSHALL, CONFIG or any other admin command.
  echo "user $REDIS_TRANSFER_SERVICE_USERNAME on #$(password_hash REDIS_TRANSFER_SERVICE_PASSWORD) resetkeys" \
    "resetchannels ~$TRANSFER_SERVICE_KEYS -@all +get +set +del +eval +evalsha +ping +hello +auth" \
    "+client|setinfo +client|setname"
  # Exactly what the gateway's rate limiter sends: EVALSHA/EVAL of Spring Cloud Gateway's token bucket script, which
  # calls GET, SETEX and TIME inside.
  echo "user $REDIS_GATEWAY_USERNAME on #$(password_hash REDIS_GATEWAY_PASSWORD) resetkeys resetchannels" \
    "~$GATEWAY_KEYS -@all +get +setex +time +eval +evalsha +ping +hello +auth +client|setinfo +client|setname"
  if [ -n "${REDIS_INSPECTOR_USERNAME:-}" ]; then
    echo "user $REDIS_INSPECTOR_USERNAME on #$(password_hash REDIS_INSPECTOR_PASSWORD) resetkeys resetchannels" \
      "~* -@all +@read -@dangerous +scan +ping +hello +auth +client|setinfo +client|setname"
  fi
} > "$ACL_FILE"
# Started as root (compose), the files go to Redis's user, and the healthcheck's password to root, which runs the
# healthcheck through docker exec. Started as Redis's user (Kubernetes, ADR-0027), they are its own already, and the
# probe that reads the password runs as that user.
if [ "$(id -u)" = 0 ]; then
  chown -R redis:redis "$RUN_DIR"
  chown root:root "$HEALTHCHECK_PASSWORD_FILE"
fi

unset REDIS_TRANSFER_SERVICE_PASSWORD REDIS_GATEWAY_PASSWORD REDIS_INSPECTOR_PASSWORD
# No persistence: the store holds only idempotency records and rate limit buckets, which a restart may lose
# (ADR-0006, ADR-0015).
exec docker-entrypoint.sh redis-server \
  --port 0 \
  --tls-port 6379 \
  --tls-cert-file "$RUN_DIR/tls/redis.crt" \
  --tls-key-file "$RUN_DIR/tls/redis.key" \
  --tls-ca-cert-file "$RUN_DIR/tls/ca.crt" \
  --tls-auth-clients no \
  --aclfile "$ACL_FILE" \
  --save "" \
  --appendonly no
