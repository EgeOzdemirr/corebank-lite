#!/bin/sh
# Development PKI (ADR-0013): one certificate authority and the server certificates it signs, for account-service's
# internal gRPC API (server.crt), for transfer-service's payment initiation API (transfer-service.crt, ADR-0026), for
# Redis (redis.crt, ADR-0006) and for Kafka (kafka.crt, ADR-0025). Clients trust only this CA. Development and tests
# only: in production the platform issues and rotates the certificates (cert-manager or a service mesh), and no CA key
# lives next to the services.
#
# Usage: infra/tls/generate-dev-certs.sh [output directory]   (default: infra/tls/generated, ignored by git)
# Run again at any time: valid files are kept, and a certificate that expires within RENEW_WITHIN_DAYS is replaced.
# A new CA also replaces every server certificate; a renewed server certificate keeps the CA, so clients need nothing,
# but the server must be restarted to load it.
set -eu

OUT="${1:-$(cd "$(dirname "$0")" && pwd)/generated}"
CA_DAYS="${CA_DAYS:-365}"
SERVER_DAYS="${SERVER_DAYS:-90}"
RENEW_WITHIN_DAYS="${RENEW_WITHIN_DAYS:-14}"
# Names the clients dial: the compose/e2e host name and a local run.
SERVER_NAMES="${SERVER_NAMES:-DNS:account-service,DNS:localhost,IP:127.0.0.1}"
TRANSFER_SERVICE_NAMES="${TRANSFER_SERVICE_NAMES:-DNS:transfer-service,DNS:localhost,IP:127.0.0.1}"
REDIS_NAMES="${REDIS_NAMES:-DNS:redis,DNS:localhost,IP:127.0.0.1}"
KAFKA_NAMES="${KAFKA_NAMES:-DNS:kafka,DNS:localhost,IP:127.0.0.1}"
SECONDS_PER_DAY=86400

mkdir -p "$OUT"
cd "$OUT"
umask 077

valid_for_a_while() {
  [ -f "$1" ] && openssl x509 -checkend "$((RENEW_WITHIN_DAYS * SECONDS_PER_DAY))" -noout -in "$1" > /dev/null
}

new_key() {
  openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 -out "$1" 2> /dev/null
}

new_ca() {
  new_key ca.key
  openssl req -new -key ca.key -subj "/CN=corebank-lite development CA" -out ca.csr
  printf 'basicConstraints=critical,CA:TRUE,pathlen:0\nkeyUsage=critical,keyCertSign,cRLSign\n' > ca.ext
  openssl x509 -req -in ca.csr -signkey ca.key -days "$CA_DAYS" -sha256 -extfile ca.ext -out ca.crt 2> /dev/null
  rm -f ca.csr ca.ext server.crt transfer-service.crt redis.crt kafka.crt
  echo "New development CA, valid for $CA_DAYS days: $OUT/ca.crt"
}

# new_server_certificate <file name> <common name> <subject alternative names>
new_server_certificate() {
  new_key "$1.key"
  openssl req -new -key "$1.key" -subj "/CN=$2" -out "$1.csr"
  printf 'basicConstraints=critical,CA:FALSE\nkeyUsage=critical,digitalSignature\nextendedKeyUsage=serverAuth\nsubjectAltName=%s\n' \
    "$3" > "$1.ext"
  openssl x509 -req -in "$1.csr" -CA ca.crt -CAkey ca.key -CAcreateserial -days "$SERVER_DAYS" -sha256 \
    -extfile "$1.ext" -out "$1.crt" 2> /dev/null
  rm -f "$1.csr" "$1.ext" ca.srl
  echo "New $2 certificate ($3), valid for $SERVER_DAYS days: $OUT/$1.crt"
}

# ensure_server_certificate <file name> <common name> <subject alternative names>
ensure_server_certificate() {
  if ! valid_for_a_while "$1.crt" || [ ! -f "$1.key" ]; then
    new_server_certificate "$1" "$2" "$3"
  else
    echo "The $2 certificate in $OUT is valid for more than $RENEW_WITHIN_DAYS days; kept."
  fi
}

if ! valid_for_a_while ca.crt || [ ! -f ca.key ]; then
  new_ca
fi
ensure_server_certificate server account-service "$SERVER_NAMES"
ensure_server_certificate transfer-service transfer-service "$TRANSFER_SERVICE_NAMES"
ensure_server_certificate redis redis "$REDIS_NAMES"
ensure_server_certificate kafka kafka "$KAFKA_NAMES"

# The certificates are public; the keys stay readable by their owner only. In the certs-init container the script
# runs as root, so the files are handed to whoever owns the output directory on the host.
chmod 644 ca.crt server.crt transfer-service.crt redis.crt kafka.crt
chmod 600 ca.key server.key transfer-service.key redis.key kafka.key
if [ "$(id -u)" = "0" ]; then
  chown "$(stat -c '%u:%g' .)" ca.crt ca.key server.crt server.key transfer-service.crt transfer-service.key \
    redis.crt redis.key kafka.crt kafka.key
fi
