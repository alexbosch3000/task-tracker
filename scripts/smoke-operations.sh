# shellcheck shell=bash disable=SC2016,SC2154
# Checks backup.sh, restore.sh and check-instance.sh of deploy/nas. Read by smoke.sh, with its functions, on a ready instance.

# The scripts run as root and call docker, as on the NAS. This image has both, so sudo is not needed here either.
# Its version is updated by hand: Dependabot does not read this file.
docker_cli=docker:29.10.2-cli@sha256:cc8dfc3346c62e18fef4a763004e6a4a09edbe23c2796b5a531bc416fea27439
# nas <commands>: runs them in the folder of the instance, and prints the exit code if it is not 0.
nas() {
  docker run --rm --network none --volume /var/run/docker.sock:/var/run/docker.sock --volume "${folder}:${folder}" \
    --workdir "${folder}" --env COMPOSE_PROJECT_NAME="task-tracker-${mode}" --env READY_TIMEOUT=1 \
    "${docker_cli}" sh -c "($1) 2>&1 || echo \"exit code \$?\"" | tee -a "${folder}/output"
}
# fake <folder> <command>: a command that answers what its standard input says. Used with PATH=$PWD/<folder>:$PATH.
fake() { mkdir -p "${folder}/$1" && { echo '#!/bin/sh'; cat; } >"${folder}/$1/$2" && chmod 755 "${folder}/$1/$2"; }

table_rows() {
  db psql -X -At -U postgres -d "$1" <<'SQL'
SELECT format('SELECT %L, count(*) FROM %I', relname, relname) FROM pg_class
WHERE relkind = 'r' AND relnamespace = 'public'::regnamespace ORDER BY relname \gexec
SQL
}
# Every table but the audit trail and its sequence, where each restore adds a row. pg_dump writes a random word in two lines.
content() { db pg_dump -U postgres --exclude-table-data='admin_event*' tasktracker | grep -v '^.\(un\)\?restrict ' | sha256sum; }
erase() {
  sql "DO \$\$ BEGIN EXECUTE (SELECT 'TRUNCATE ' || string_agg(relname, ', ') FROM pg_class
       WHERE relkind = 'r' AND relnamespace = 'public'::regnamespace AND relname <> 'flyway_schema_history'); END \$\$"
}
started_at() { docker inspect -f '{{.State.StartedAt}}' "$(compose ps -q task-tracker)"; }
databases() { sql "SELECT string_agg(datname, ' ' ORDER BY datname) FROM pg_database WHERE datname LIKE 'tasktracker%'"; }

sql "INSERT INTO device (id, user_id, name, kind) SELECT gen_random_uuid(), id, 'Invented', 'pwa' FROM app_user;
     INSERT INTO task (id, user_id, title, note)
       SELECT gen_random_uuid(), id, 'Invented title ' || i, E'Été, \"quotes\",\ttab\nand line' FROM app_user, generate_series(1, 300) i;
     INSERT INTO work_session (id, task_id, started_at, ended_at) SELECT gen_random_uuid(), id, now() - interval '1 hour', now() FROM task;
     INSERT INTO command (id, user_id, device_id, sequence, type, payload, occurred_at, outcome)
       SELECT gen_random_uuid(), user_id, id, 1, 'create-task', '{\"text\": \"Invented title\"}', now(), 'applied' FROM device" >/dev/null

# --- backup.sh
expect "backup: made"                             "backup: backups/task-tracker_*Z.dump, * bytes, 1 dumps kept" nas 'sh backup.sh'
dump=$(nas 'ls backups/*')
sum=$(nas 'sha256sum backups/*')
expect "backup: for root only"                    "700 0 600 0" nas 'echo $(stat -c "%a %u" backups backups/*)'
# pg_dump that stops in the middle, then a dump that lost its last 100 bytes without any error.
fake stopped docker <<<'head -c 9000 backups/*.dump; exit 1'
fake cut docker <<<'case "$*" in *pg_dump*) head -c $(($(cat backups/*.dump | wc -c) - 100)) backups/*.dump ;; *) exec /usr/local/bin/docker "$@" ;; esac'
expect "backup: failure of pg_dump"               "*the dump failed, nothing was saved*exit code 1" nas 'PATH=$PWD/stopped:$PATH sh backup.sh'
expect "backup: dump that lost its end"           "*cannot be read back, nothing was saved*exit code 1" nas 'PATH=$PWD/cut:$PATH sh backup.sh'
expect "backup: only the good dump is left, unchanged" "${sum}" nas 'sha256sum backups/*'

# 100 days from 2026-10-01, at 1:30, after a power cut that left a partial dump. No dump on 2026-12-30. A failure on 2027-01-07, two dumps on 2027-01-08, the last day.
fake rotation date <<<'exec /bin/date -d "@${NOW}" "$@"'
fake rotation docker <<<'case "$*" in *pg_dump*) echo dump; exit "${FAILS:-0}" ;; *) cat >/dev/null ;; esac'
expect "backup: 14 days, 8 weeks, and the files with another name" "before-lot-2.dump \
11-22T01 11-29T01 12-06T01 12-13T01 12-20T01 \
12-25T01 12-26T01 12-27T01 12-28T01 12-29T01 12-31T01 01-01T01 01-02T01 01-03T01 01-04T01 01-05T01 01-06T01 01-07T01 01-08T01 01-08T11" nas '
  cp backup.sh rotation && cd rotation && mkdir backups && touch backups/before-lot-2.dump && touch -d @0 backups/partial-7 && PATH=$PWD:$PATH
  run() { NOW=$((1790818200 + $1 * 86400 + $2 * 3600)) FAILS=${3:-0} sh backup.sh >/dev/null 2>&1; }
  for day in $(seq 0 99); do [ "${day}" = 90 ] || run "${day}" 0; [ "${day}" != 98 ] || run "${day}" 5 1; done
  run 99 10
  echo $(ls backups | sed "s/^task-tracker_.*_20..-\(.*\)-30-00Z.dump/\1/")'

# Everything that the three scripts have written above: DSM sends it by email.
expect "scripts: no title in their output"        0 grep -c 'Invented title' "${folder}/output"
for secret in database-password master-key; do
  expect "scripts: no ${secret} in their output"  0 grep -cF -- "$(as_root -c "cat /nas/secrets/${secret}")" "${folder}/output"
done
start
expect "no title in the log after all this"       0 logs_with 'Invented title'
