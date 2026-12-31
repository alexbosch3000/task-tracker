#!/bin/sh
# Replaces the database with a dump of the folder backups. Run as root, by hand: docs/operations.md.
#   restore.sh backups/<dump>               refused if the current database holds data
#   restore.sh --overwrite backups/<dump>   the current database is kept beside, as tasktracker_previous
# The dump goes into a new database, which takes the name of the current one at the end, in one transaction:
# whatever fails before that, the current database is intact. The application is stopped meanwhile.
set -eu
PATH="${PATH}:/usr/local/bin"
cd "$(dirname "$0")"

fail() { echo "restore: $1" >&2; exit 1; }
[ "$(id -u)" = 0 ] || fail "run it with sudo"
overwrite=false
if [ "${1:-}" = --overwrite ]; then overwrite=true; shift; fi
[ $# = 1 ] || fail "usage: restore.sh [--overwrite] backups/<dump>"
dump=$1
[ -f "${dump}" ] || fail "no file ${dump} in $(pwd)"

postgres() { docker compose exec -T postgres "$@"; }
# Terse: the detail of an error holds the refused row, so the title of the task (rule 6 of CLAUDE.md).
sql() {
  docker compose exec -T --env PGOPTIONS='-c client_min_messages=warning' postgres \
    psql -X -q -At -v ON_ERROR_STOP=1 -v VERBOSITY=terse -U postgres "$@"
}
# One line for each table: name|number of rows.
rows() {
  sql -d "$1" <<'SQL'
SELECT format('SELECT %L, count(*) FROM public.%I', relname, relname) FROM pg_class
WHERE relkind = 'r' AND relnamespace = 'public'::regnamespace ORDER BY relname \gexec
SQL
}
# The application creates its tables when it starts: a database is empty when they have no row, not when they are absent.
holds_data() {
  current=$(rows tasktracker) || fail "the current database cannot be read"
  printf '%s\n' "${current}" | grep -v '^flyway_schema_history|' | grep -q '|[1-9]'
}

# Everything that can be refused is refused here, before anything stops.
postgres pg_restore --file=/dev/null <"${dump}" || fail "${dump} cannot be read, nothing was changed"
if [ "${overwrite}" = false ] && holds_data; then
  fail "the current database holds data, nothing was changed. To replace it: restore.sh --overwrite ${dump}"
fi

give_up() {
  trap - EXIT
  docker compose up -d || true
  fail "failed, the current database is intact"
}
trap give_up EXIT
trap 'exit 1' HUP INT TERM
docker compose stop task-tracker

sql -c 'DROP DATABASE IF EXISTS tasktracker_new' -c 'CREATE DATABASE tasktracker_new OWNER tasktracker' </dev/null
# As the owner of the database, not as a superuser. Through psql, because pg_restore shows the row that is refused.
postgres bash -o pipefail -c 'pg_restore --file=- | psql -X -q -1 -o /dev/null -v ON_ERROR_STOP=1 \
  -v VERBOSITY=terse -U tasktracker -d tasktracker_new' <"${dump}"
restored=$(rows tasktracker_new)

# Looked at again, now that the application is stopped: a client can have sent something meanwhile.
if holds_data; then former=tasktracker_previous replaced=true; else former=tasktracker_empty replaced=false; fi
sql -d tasktracker_new -v target="$(basename "${dump}")" -v replaced="${replaced}" <<'SQL'
INSERT INTO admin_event (actor, action, target, detail)
VALUES ('restore.sh', 'restore-database', :'target', jsonb_build_object('dataReplaced', :'replaced'::boolean));
SQL
sql -c "DROP DATABASE IF EXISTS ${former}" </dev/null
sql -1 -c "ALTER DATABASE tasktracker RENAME TO ${former}" -c 'ALTER DATABASE tasktracker_new RENAME TO tasktracker' </dev/null
trap - EXIT

# Creates the container again if IMAGE_TAG has changed: the earlier version never meets the newer database.
docker compose up -d
[ "${replaced}" = true ] || sql -c 'DROP DATABASE tasktracker_empty' </dev/null
tries=0
until docker compose exec -T task-tracker wget -q -T 10 -O /dev/null http://127.0.0.1:8080/readyz </dev/null 2>/dev/null; do
  tries=$((tries + 1))
  [ "${tries}" -lt 60 ] ||
    fail "${dump} is restored, but the application is not ready. Read: sudo docker compose logs --tail 50"
  sleep 2
done

echo "restore: rows of each table"
printf '%s\n' "${restored}" | tr '|' ' '
[ "${replaced}" = false ] || echo "restore: the former database is kept as tasktracker_previous, until the next restore"
echo "restore: ${dump} is restored, the application is ready"
