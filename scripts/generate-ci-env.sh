#!/usr/bin/env bash
# Writes a .env for a CI run of docker compose (the compose smoke and upgrade jobs and the P4 standalone job): the examples of .env.example, then
# a random value for every secret, which lives only as long as the run. A later line overrides an earlier one, so the
# generated values replace the examples. Every database role has a password of its own, and so has PostgreSQL's
# administrator (ADR-0029). Refuses to overwrite an existing .env.
set -euo pipefail
cd "$(dirname "$0")/.."

[[ ! -e .env ]] || { echo "generate-ci-env.sh: .env exists; it is never overwritten" >&2; exit 1; }

cp .env.example .env
{
  echo "ACCOUNT_PII_KEYS=1:$(openssl rand -base64 32)"
  echo "ACCOUNT_TCKN_INDEX_KEY=$(openssl rand -base64 32)"
  echo "TRANSFER_PII_KEYS=1:$(openssl rand -base64 32)"
  echo "TRANSFER_IDEMPOTENCY_HMAC_KEY=$(openssl rand -base64 32)"
  echo "AUDIT_PII_KEYS=1:$(openssl rand -base64 32)"
  echo "AUDIT_SUBJECT_INDEX_KEY=$(openssl rand -base64 32)"
  echo "OPEN_BANKING_PII_KEYS=1:$(openssl rand -base64 32)"
  echo "AML_PII_KEYS=1:$(openssl rand -base64 32)"
  echo "ITGC_PII_KEYS=1:$(openssl rand -base64 32)"
  echo "AML_IBAN_INDEX_KEY=$(openssl rand -base64 32)"
  for name in POSTGRES_ADMIN_PASSWORD ACCOUNT_DB_PASSWORD TRANSFER_DB_PASSWORD AUDIT_DB_PASSWORD \
      NOTIFICATION_DB_PASSWORD OPEN_BANKING_DB_PASSWORD AML_DB_PASSWORD ITGC_DB_PASSWORD REDIS_TRANSFER_SERVICE_PASSWORD \
      REDIS_GATEWAY_PASSWORD GRAFANA_ADMIN_PASSWORD KEYCLOAK_ADMIN_PASSWORD COREBANK_DEMO_USER_PASSWORD \
      COREBANK_AML_USER_PASSWORD COREBANK_ITGC_USER_PASSWORD COREBANK_INFOSEC_USER_PASSWORD \
      ITGC_CONTROLS_CLIENT_SECRET AUDIT_SERVICE_CLIENT_SECRET \
      TRANSFER_SERVICE_CLIENT_SECRET OPEN_BANKING_SERVICE_CLIENT_SECRET DEMO_TPP_CLIENT_SECRET KAFKA_ADMIN_PASSWORD \
      KAFKA_ACCOUNT_SERVICE_PASSWORD KAFKA_TRANSFER_SERVICE_PASSWORD KAFKA_AUDIT_SERVICE_PASSWORD \
      KAFKA_NOTIFICATION_SERVICE_PASSWORD KAFKA_OPEN_BANKING_SERVICE_PASSWORD KAFKA_AML_MONITOR_PASSWORD \
      KAFKA_ITGC_CONTROLS_PASSWORD KAFKA_GATEWAY_PASSWORD KAFKA_SYNTHETIC_GENERATOR_PASSWORD; do
    echo "$name=$(openssl rand -hex 24)"
  done
} >> .env
