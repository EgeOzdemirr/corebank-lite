#!/bin/sh
# Creates the databases of the other services next to the account-service one (each service owns its database).
# SERVICE_DATABASES is a space-separated list of database names, set in docker-compose.yml from .env.
# PostgreSQL runs scripts in /docker-entrypoint-initdb.d only when the data volume is empty, i.e. on the first start.
# A database added to the list later is therefore not created on an existing volume: recreate the volume with
# "docker compose down -v" (this deletes all local data) and start again.
set -eu

for database in $SERVICE_DATABASES; do
    psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" <<EOSQL
CREATE DATABASE "$database" OWNER "$POSTGRES_USER";
EOSQL
done
