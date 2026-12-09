#!/bin/sh
# Creates every service database that does not exist yet (ADR-0026). Each service owns one database in the same
# PostgreSQL, and every database belongs to the one user the services share (POSTGRES_USER, whose password is
# ACCOUNT_DB_PASSWORD's), so a new database needs no new user and no new password. Running it again changes nothing: a
# database that exists is left as it is and is not an error.
#
# docker compose runs it on every "up" (postgres-databases), so a database added to SERVICE_DATABASES later is also
# created on an existing data volume; the end-to-end tests run it from PostgreSQL's init directory. Needs
# SERVICE_DATABASES (names separated by spaces), POSTGRES_USER and POSTGRES_DB; connects to PGHOST with PGPASSWORD, or
# over the local socket when PGHOST is not set.
set -eu

for database in $SERVICE_DATABASES; do
  # The name goes into SQL below, so only lower-case letters, digits and underscores are accepted.
  case "$database" in
    "" | [!a-z_]* | *[!a-z0-9_]*)
      echo "create-databases.sh: refusing database name '$database'" >&2
      exit 1
      ;;
  esac
  exists=$(psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" --tuples-only --no-align \
    --command "SELECT 1 FROM pg_database WHERE datname = '$database'")
  if [ "$exists" = 1 ]; then
    echo "create-databases.sh: $database exists, left as it is"
  else
    createdb --username "$POSTGRES_USER" --owner "$POSTGRES_USER" "$database"
    echo "create-databases.sh: created $database"
  fi
done
