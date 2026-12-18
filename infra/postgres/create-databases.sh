#!/bin/sh
# Gives every service a database of its own, owned by a role of its own (ADR-0029). For each entry of
# SERVICE_DATABASES it creates the role if it is missing and sets its password, creates the database if it is
# missing, and hands the database, its public schema and every table, sequence, view, routine and type in it to the
# role. Only the role may connect: CONNECT and TEMPORARY are taken from PUBLIC on every database. The administrator
# (POSTGRES_USER, a superuser) keeps access to all of them and is used by no service.
#
# Running it again changes nothing but the passwords, which it sets from the environment every time: an existing role,
# database or object is left as it is when it already belongs to the right role. That is also the upgrade path of a
# data volume from the time the services shared the administrator (ADR-0026): its databases and objects move to the
# new roles, and nothing is deleted.
#
# docker compose runs it on every "up" (postgres-databases), kind as a Job, and the end-to-end tests from
# PostgreSQL's init directory. Needs:
#   SERVICE_DATABASES  entries "<database>:<role variable>:<password variable>" separated by spaces, for example
#                      "corebank_account:ACCOUNT_DB_USERNAME:ACCOUNT_DB_PASSWORD"; the variables hold the role's name
#                      and password
#   POSTGRES_USER      the administrator, which no entry may name
#   POSTGRES_DB        a database to connect to for the statements that concern the whole server
# Connects to PGHOST with PGPASSWORD, or over the local socket when PGHOST is not set. Never prints a password.
set -eu

fail() {
  echo "create-databases.sh: $*" >&2
  exit 1
}

# Names go into SQL as identifiers (quoted by psql), and are still kept to lower-case letters, digits and underscores.
check_name() { # check_name <what> <name>
  case "$2" in
    "" | [!a-z_]* | *[!a-z0-9_]*) fail "refusing $1 '$2'" ;;
  esac
}

# Environment variable names: upper-case letters, digits and underscores.
check_variable() { # check_variable <name>
  case "$1" in
    "" | [!A-Z_]* | *[!A-Z0-9_]*) fail "refusing variable name '$1'" ;;
  esac
}

# The value of the environment variable named $1, without evaluating anything else.
variable() {
  printenv "$1" || true
}

# POSIX sh has no local variables, so this one uses a name no caller does.
admin_psql() { # admin_psql <database> [psql options]: the administrator's session, stopping at the first error
  session_database=$1
  shift
  psql --quiet --no-psqlrc -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$session_database" "$@"
}

ensure_role_and_database() { # ensure_role_and_database <database> <role> <password variable>
  admin_psql "$POSTGRES_DB" -v database="$1" -v role="$2" <<SQL
\getenv password $3
SELECT format('CREATE ROLE %I LOGIN', :'role') WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = :'role')
\gexec
ALTER ROLE :"role" WITH LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS PASSWORD :'password';
SELECT format('CREATE DATABASE %I OWNER %I', :'database', :'role')
  WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = :'database')
\gexec
ALTER DATABASE :"database" OWNER TO :"role";
REVOKE ALL ON DATABASE :"database" FROM PUBLIC;
GRANT CONNECT, TEMPORARY ON DATABASE :"database" TO :"role";
SQL
}

# Flyway created the objects as the user the service connected as; on a volume from before ADR-0029 that was the
# administrator. A sequence that belongs to a column follows its table, and an index its table.
hand_objects_to_role() { # hand_objects_to_role <database> <role>
  admin_psql "$1" -v role="$2" <<'SQL'
ALTER SCHEMA public OWNER TO :"role";
SELECT set_config('corebank.owner', :'role', false) \g /dev/null
DO $$
DECLARE
  owner_role text := current_setting('corebank.owner');
  item record;
BEGIN
  FOR item IN
    SELECT c.oid::regclass AS name,
           CASE c.relkind WHEN 'S' THEN 'SEQUENCE' WHEN 'v' THEN 'VIEW' WHEN 'm' THEN 'MATERIALIZED VIEW'
                          WHEN 'f' THEN 'FOREIGN TABLE' ELSE 'TABLE' END AS kind
      FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
     WHERE n.nspname = 'public' AND c.relkind IN ('r', 'p', 'v', 'm', 'f', 'S')
       AND pg_get_userbyid(c.relowner) <> owner_role
       AND NOT EXISTS (SELECT FROM pg_depend d WHERE d.classid = 'pg_class'::regclass AND d.objid = c.oid
                                                 AND d.deptype IN ('a', 'i'))
  LOOP
    EXECUTE format('ALTER %s %s OWNER TO %I', item.kind, item.name, owner_role);
  END LOOP;
  FOR item IN
    SELECT p.oid::regprocedure AS name FROM pg_proc p JOIN pg_namespace n ON n.oid = p.pronamespace
     WHERE n.nspname = 'public' AND pg_get_userbyid(p.proowner) <> owner_role
  LOOP
    EXECUTE format('ALTER ROUTINE %s OWNER TO %I', item.name, owner_role);
  END LOOP;
  FOR item IN
    SELECT t.oid::regtype AS name FROM pg_type t JOIN pg_namespace n ON n.oid = t.typnamespace
     WHERE n.nspname = 'public' AND t.typtype IN ('e', 'd', 'r') AND pg_get_userbyid(t.typowner) <> owner_role
  LOOP
    EXECUTE format('ALTER TYPE %s OWNER TO %I', item.name, owner_role);
  END LOOP;
END
$$;
SQL
}

check_name "administrator" "$POSTGRES_USER"
roles=" "
for entry in $SERVICE_DATABASES; do
  database=${entry%%:*}
  variables=${entry#*:}
  role_variable=${variables%%:*}
  password_variable=${variables#*:}
  if [ "$database" = "$entry" ] || [ "$role_variable" = "$variables" ]; then
    fail "entry '$entry' is not <database>:<role variable>:<password variable>"
  fi
  check_name "database" "$database"
  check_variable "$role_variable"
  check_variable "$password_variable"
  role=$(variable "$role_variable")
  check_name "role in $role_variable" "$role"
  if [ "$role" = "$POSTGRES_USER" ]; then
    fail "$role_variable names the administrator; every service needs a role of its own (ADR-0029, update-env.sh)"
  fi
  case "$roles" in
    *" $role "*) fail "$role_variable names $role, which another database already has" ;;
  esac
  roles="$roles$role "
  [ -n "$(variable "$password_variable")" ] || fail "$password_variable is empty"

  ensure_role_and_database "$database" "$role" "$password_variable"
  hand_objects_to_role "$database" "$role"
  echo "create-databases.sh: $database belongs to $role, the only role besides the administrator that may connect"
done

# The maintenance databases too: a service's role reaches nothing but its own database.
admin_psql "$POSTGRES_DB" <<'SQL'
REVOKE ALL ON DATABASE postgres FROM PUBLIC;
REVOKE ALL ON DATABASE template1 FROM PUBLIC;
SQL
