#!/usr/bin/env bash
# Writes a .env for a CI run of docker compose (the compose smoke and upgrade jobs and the P4 standalone job): the examples of .env.example, then
# a random value for every secret, which lives only as long as the run. A later line overrides an earlier one, so the
# generated values replace the examples. All services share one database user, whose password PostgreSQL takes from
# ACCOUNT_DB_PASSWORD. Refuses to overwrite an existing .env.
set -euo pipefail
cd "$(dirname "$0")/.."

[[ ! -e .env ]] || { echo "generate-ci-env.sh: .env exists; it is never overwritten" >&2; exit 1; }

cp .env.example .env
database_password=$(openssl rand -hex 24)
{
  for name in ACCOUNT_DB_PASSWORD TRANSFER_DB_PASSWORD AUDIT_DB_PASSWORD NOTIFICATION_DB_PASSWORD \
      OPEN_BANKING_DB_PASSWORD AML_DB_PASSWORD; do
    echo "$name=$database_password"
  done
  echo "ACCOUNT_PII_KEYS=1:$(openssl rand -base64 32)"
  echo "ACCOUNT_TCKN_INDEX_KEY=$(openssl rand -base64 32)"
  echo "TRANSFER_PII_KEYS=1:$(openssl rand -base64 32)"
  echo "TRANSFER_IDEMPOTENCY_HMAC_KEY=$(openssl rand -base64 32)"
  echo "AUDIT_PII_KEYS=1:$(openssl rand -base64 32)"
  echo "OPEN_BANKING_PII_KEYS=1:$(openssl rand -base64 32)"
  for name in REDIS_TRANSFER_SERVICE_PASSWORD REDIS_GATEWAY_PASSWORD GRAFANA_ADMIN_PASSWORD KEYCLOAK_ADMIN_PASSWORD \
      COREBANK_DEMO_USER_PASSWORD TRANSFER_SERVICE_CLIENT_SECRET OPEN_BANKING_SERVICE_CLIENT_SECRET \
      DEMO_TPP_CLIENT_SECRET KAFKA_ADMIN_PASSWORD KAFKA_ACCOUNT_SERVICE_PASSWORD \
      KAFKA_TRANSFER_SERVICE_PASSWORD KAFKA_AUDIT_SERVICE_PASSWORD KAFKA_NOTIFICATION_SERVICE_PASSWORD \
      KAFKA_OPEN_BANKING_SERVICE_PASSWORD KAFKA_AML_MONITOR_PASSWORD KAFKA_SYNTHETIC_GENERATOR_PASSWORD; do
    echo "$name=$(openssl rand -hex 24)"
  done
} >> .env
