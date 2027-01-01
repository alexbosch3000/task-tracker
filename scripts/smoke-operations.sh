# shellcheck shell=bash disable=SC2016,SC2154
# Checks backup.sh, restore.sh and check-instance.sh of deploy/nas. Read by smoke.sh, with its functions, on a ready instance.

# The scripts run as root and call docker, as on the NAS. This image has both, so sudo is not needed here either.
# Its version is updated by hand: Dependabot does not read this file.
docker_cli=docker:29.10.2-cli@sha256:cc8dfc3346c62e18fef4a763004e6a4a09edbe23c2796b5a531bc416fea27439
# nas <commands>: runs them in the project folder, and prints the exit code if it is not 0. BACKUPS is the folder of the dumps.
# Quiet: the first call downloads the image, and its messages must not mix with the output that is checked.
nas() {
  docker run --rm --quiet --network none --volume /var/run/docker.sock:/var/run/docker.sock --volume "${folder}:${folder}" \
    --workdir "${project}" --env BACKUPS="${volumes}/backups" --env COMPOSE_PROJECT_NAME="task-tracker-${mode}" --env READY_TIMEOUT=1 \
    "${docker_cli}" sh -c "($1) 2>&1 || echo \"exit code \$?\"" | tee -a "${folder}/output"
}
# fake <folder> <command>: a command that answers what its standard input says. Used with PATH=$PWD/<folder>:$PATH.
fake() { mkdir -p "${project}/$1" && { echo '#!/bin/sh'; cat; } >"${project}/$1/$2" && chmod 755 "${project}/$1/$2"; }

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
expect "backup: made"                             "backup: ${volumes}/backups/task-tracker_*Z.dump, * bytes, 1 dumps kept" nas 'sh backup.sh'
dump=$(nas 'ls $BACKUPS/*')
sum=$(nas 'sha256sum $BACKUPS/*')
expect "backup: for root only"                    "700 0 600 0" nas 'echo $(stat -c "%a %u" $BACKUPS $BACKUPS/*)'
# pg_dump that stops in the middle, then a dump that lost its last 100 bytes without any error.
fake stopped docker <<<'head -c 9000 $BACKUPS/*.dump; exit 1'
fake cut docker <<<'case "$*" in *pg_dump*) head -c $(($(cat $BACKUPS/*.dump | wc -c) - 100)) $BACKUPS/*.dump ;; *) exec /usr/local/bin/docker "$@" ;; esac'
expect "backup: failure of pg_dump"               "*the dump failed, nothing was saved*exit code 1" nas 'PATH=$PWD/stopped:$PATH sh backup.sh'
expect "backup: dump that lost its end"           "*cannot be read back, nothing was saved*exit code 1" nas 'PATH=$PWD/cut:$PATH sh backup.sh'
expect "backup: only the good dump is left, unchanged" "${sum}" nas 'sha256sum $BACKUPS/*'

# 100 days from 2026-10-01, at 1:30, after a power cut that left a partial dump. No dump on 2026-12-30. A failure on 2027-01-07, two dumps on 2027-01-08, the last day.
fake rotation date <<<'exec /bin/date -d "@${NOW}" "$@"'
fake rotation docker <<<'case "$*" in *pg_dump*) echo dump; exit "${FAILS:-0}" ;; *) cat >/dev/null ;; esac'
expect "backup: 14 days, 8 weeks, and the files with another name" "before-lot-2.dump \
11-22T01 11-29T01 12-06T01 12-13T01 12-20T01 \
12-25T01 12-26T01 12-27T01 12-28T01 12-29T01 12-31T01 01-01T01 01-02T01 01-03T01 01-04T01 01-05T01 01-06T01 01-07T01 01-08T01 01-08T11" nas '
  cp backup.sh rotation && cd rotation && echo "VOLUMES_DIR=$PWD" >.env && mkdir backups && touch backups/before-lot-2.dump && touch -d @0 backups/partial-7 && PATH=$PWD:$PATH
  run() { NOW=$((1790818200 + $1 * 86400 + $2 * 3600)) FAILS=${3:-0} sh backup.sh >/dev/null 2>&1; }
  for day in $(seq 0 99); do [ "${day}" = 90 ] || run "${day}" 0; [ "${day}" != 98 ] || run "${day}" 5 1; done
  run 99 10
  echo $(ls backups | sed "s/^task-tracker_.*_20..-\(.*\)-30-00Z.dump/\1/")'

# A typing error in VOLUMES_DIR: no second database, and no silence.
nas 'mkdir typo && cp ./*.sh typo && printf "PUID=1026\nVOLUMES_DIR=/invented\n" >typo/.env' >/dev/null
expect "VOLUMES_DIR: refused by prepare.sh"       "*must be an existing folder*exit code 1" nas 'sh typo/prepare.sh'
expect "VOLUMES_DIR: refused by backup.sh"        "*no folder backups*exit code 1" nas 'sh typo/backup.sh'
expect "VOLUMES_DIR: a line of check-instance.sh" "PROBLEM: no folder backups*ACTION: *exit code 1" nas 'sh typo/check-instance.sh'

# --- restore.sh
rows=$(table_rows tasktracker)
content=$(content)
started=$(started_at)
nas "head -c \$((\$(wc -c <${dump}) - 100)) ${dump} >\$BACKUPS/cut.dump" >/dev/null
expect "restore: refused on a database with data" "*holds data, nothing was changed*exit code 1" nas "sh restore.sh ${dump}"
expect "restore: refused with a dump that lost its end" "*cannot be read, nothing was changed*exit code 1" nas 'sh restore.sh --overwrite $BACKUPS/cut.dump'
expect "restore: a refusal stops nothing"         "${started}" started_at

# As after an installation: the application has created its tables, without a row.
erase >/dev/null
expect "restore: on an empty database"            "*restore: ${dump} is restored, the application is ready" nas "sh restore.sh ${dump}"
expect "restore: same number of rows in each table" "${rows/admin_event|0/admin_event|1}" table_rows tasktracker
expect "restore: same schema and same content"    "${content}" content
expect "restore: the application is ready"        200 status "${main}" /readyz
expect "restore: everything belongs to the application" 0 sql "SELECT count(*) FROM (
  SELECT relowner AS owner FROM pg_class WHERE relnamespace = 'public'::regnamespace AND relkind IN ('r', 'v', 'S')
  UNION ALL SELECT extowner FROM pg_extension WHERE extname = 'btree_gist') x WHERE owner <> 'tasktracker'::regrole"
expect "restore: leaves a trace"                  "restore.sh|restore-database|${dump##*/}|{\"dataReplaced\": false}" \
  sql "SELECT actor, action, target, detail FROM admin_event"
expect "restore: no other database is left"       tasktracker databases

sql "INSERT INTO task (id, user_id, title) SELECT gen_random_uuid(), id, 'Invented title, later' FROM app_user" >/dev/null
expect "restore: replaces the data when asked"    "*kept as tasktracker_previous*is restored, the application is ready" nas "sh restore.sh --overwrite ${dump}"
expect "restore: the later task is gone"          "${content}" content
expect "restore: and kept in the former database" 1 \
  db psql -X -At -U postgres -d tasktracker_previous -c "SELECT count(*) FROM task WHERE title = 'Invented title, later'"

# A row that is accepted here and refused in the new database: the message must not show it.
sql "ALTER TABLE task ADD CONSTRAINT only_here CHECK (current_database() = 'tasktracker')" >/dev/null
refused=$(nas 'sleep 1; sh backup.sh' | sed 's/backup: \([^,]*\),.*/\1/')
content=$(content)
expect "restore: failure in the middle"           "*violates check constraint*the current database is intact*exit code 1" nas "sh restore.sh --overwrite ${refused}"
expect "restore: the database is intact"          "${content}" content
wait_ready
expect "restore: the application is started again" 200 status "${main}" /readyz

# --- check-instance.sh
fake full df <<<'printf "Filesystem 1024-blocks Used Available Capacity Mounted\n/dev/invented 100 80 20 80%% /\n"'
fake almost df <<<'printf "Filesystem 1024-blocks Used Available Capacity Mounted\n/dev/invented 100 79 21 79%% /\n"'
aged() { echo "touch -d @\$((\$(date +%s) - $1 * 3600)) \$BACKUPS/task-tracker_*; PATH=\$PWD/$2:\$PATH sh check-instance.sh"; }
expect "check: nothing to say"                    "check: ready, last backup task-tracker_*.dump, disk 79 % full" nas "$(aged 25 almost)"
expect "check: old backup"                        "PROBLEM: no backup for 26 hours, the last one is task-tracker_*. ACTION: *exit code 1" nas "$(aged 27 almost)"
expect "check: disk"                              "PROBLEM: the disk is 80 % full. ACTION: *exit code 1" nas "$(aged 25 full)"
# What a power cut leaves in the middle of a dump.
expect "check: a partial dump is not a backup"    "PROBLEM: no backup for 26 hours*exit code 1" nas "touch \$BACKUPS/partial-7; $(aged 27 almost)"
compose stop postgres >/dev/null 2>&1
expect "check: PostgreSQL stopped"                "PROBLEM: the application does not reach PostgreSQL. ACTION: *exit code 1" nas "$(aged 25 almost)"
expect "check: every problem has its line"        3 grep -c '^PROBLEM.*ACTION' <(nas "$(aged 27 full)")
expect "backup: PostgreSQL stopped"               "*the dump failed, nothing was saved*exit code 1" nas 'sh backup.sh'
compose stop task-tracker >/dev/null 2>&1
expect "check: application stopped"               "PROBLEM: the application does not answer. ACTION: *exit code 1" nas "$(aged 25 almost)"

# Everything that the three scripts have written above: DSM sends it by email.
expect "scripts: no title in their output"        0 grep -c 'Invented title' "${folder}/output"
for secret in database-password master-key; do
  expect "scripts: no ${secret} in their output"  0 grep -cF -- "$(as_root -c "cat ${project}/secrets/${secret}")" "${folder}/output"
done
start
expect "no title in the log after all this"       0 logs_with 'Invented title'
