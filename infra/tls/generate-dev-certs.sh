#!/bin/sh
# Development PKI of the internal gRPC API (ADR-0013): one certificate authority and one server certificate for
# account-service. transfer-service trusts only this CA. Development and tests only: in production the platform
# issues and rotates the certificates (cert-manager or a service mesh), and no CA key lives next to the services.
#
# Usage: infra/tls/generate-dev-certs.sh [output directory]   (default: infra/tls/generated, ignored by git)
# Run again at any time: valid files are kept, and a certificate that expires within RENEW_WITHIN_DAYS is replaced.
# A new CA also replaces the server certificate; a renewed server certificate keeps the CA, so clients need nothing.
set -eu

OUT="${1:-$(cd "$(dirname "$0")" && pwd)/generated}"
CA_DAYS="${CA_DAYS:-365}"
SERVER_DAYS="${SERVER_DAYS:-90}"
RENEW_WITHIN_DAYS="${RENEW_WITHIN_DAYS:-14}"
# Names transfer-service dials: the compose/e2e host name and a local run.
SERVER_NAMES="${SERVER_NAMES:-DNS:account-service,DNS:localhost,IP:127.0.0.1}"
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
  rm -f ca.csr ca.ext server.crt
  echo "New development CA, valid for $CA_DAYS days: $OUT/ca.crt"
}

new_server_certificate() {
  new_key server.key
  openssl req -new -key server.key -subj "/CN=account-service" -out server.csr
  printf 'basicConstraints=critical,CA:FALSE\nkeyUsage=critical,digitalSignature\nextendedKeyUsage=serverAuth\nsubjectAltName=%s\n' \
    "$SERVER_NAMES" > server.ext
  openssl x509 -req -in server.csr -CA ca.crt -CAkey ca.key -CAcreateserial -days "$SERVER_DAYS" -sha256 \
    -extfile server.ext -out server.crt 2> /dev/null
  rm -f server.csr server.ext ca.srl
  echo "New account-service certificate ($SERVER_NAMES), valid for $SERVER_DAYS days: $OUT/server.crt"
}

if ! valid_for_a_while ca.crt || [ ! -f ca.key ]; then
  new_ca
fi
if ! valid_for_a_while server.crt || [ ! -f server.key ]; then
  new_server_certificate
else
  echo "Certificates in $OUT are valid for more than $RENEW_WITHIN_DAYS days; kept."
fi

# The certificates are public; the keys stay readable by their owner only. In the certs-init container the script
# runs as root, so the files are handed to whoever owns the output directory on the host.
chmod 644 ca.crt server.crt
chmod 600 ca.key server.key
if [ "$(id -u)" = "0" ]; then
  chown "$(stat -c '%u:%g' .)" ca.crt ca.key server.crt server.key
fi
