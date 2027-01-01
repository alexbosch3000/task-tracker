#!/usr/bin/env bash
# Installs the project of deploy/nas in two empty folders, project and volumes, as on the NAS, with an image that is already built.
#   smoke.sh check   starts it, checks it, removes it
#   smoke.sh run     starts it on ports 8080 and 8081 until Ctrl-C, then removes it
#   smoke.sh observe the same, with the dashboard of the folder observability on port 3000
# The files belong to other users than yours: they are written and erased by a container, so sudo is not needed.
set -euo pipefail
cd "$(dirname "$0")/.."

mode="${1:?check, run or observe}"
: "${IMAGE_TAG:?tag of the image to start}"
if [[ "${mode}" == check ]]; then main=18085 admin=18086; else main=8080 admin=8081; fi

postgres=$(sed -n 's/^ *image: \(postgres:.*\)$/\1/p' deploy/nas/docker-compose.yml)
grep -qF "image: ${postgres}" backend/src/test/docker-compose.yml ||
  { echo "smoke: the tests and the NAS do not use the same image of PostgreSQL" >&2; exit 1; }

folder=$(mktemp -d)
project="${folder}/project" volumes="${folder}/volumes"
files=(--file "${project}/docker-compose.yml")
[[ "${mode}" != observe ]] || files+=(--file "${project}/observability/docker-compose.yml")
compose() { docker compose --project-name "task-tracker-${mode}" --project-directory "${project}" "${files[@]}" "$@"; }
as_root() { docker run --rm --network none --user 0 --volume "${folder}:${folder}" --entrypoint sh "${postgres}" "$@"; }
remove() {
  compose down --volumes --timeout 5 >/dev/null 2>&1 || true
  as_root -c "find '${folder}' -mindepth 1 -delete" && rmdir "${folder}"
}
trap remove EXIT

mkdir "${project}" "${volumes}"
cp -R deploy/nas/. "${project}"
[[ "${mode}" != observe ]] || cp -R observability "${project}"
sed -e "s/^IMAGE_TAG=.*/IMAGE_TAG=${IMAGE_TAG}/" -e "s/^HOST_PORT=.*/HOST_PORT=${main}/" \
  -e "s/^ADMIN_PORT=.*/ADMIN_PORT=${admin}/" -e "s|^VOLUMES_DIR=.*|VOLUMES_DIR=${volumes}|" deploy/nas/.env.example >"${project}/.env"
as_root "${project}/prepare.sh"

status() { curl -s -o /dev/null -m 5 -w '%{http_code}' "http://127.0.0.1:$1$2" || true; }
wait_ready() {
  for _ in {1..60}; do
    [[ "$(status "${main}" /readyz)" != 200 ]] || return 0
    sleep 1
  done
  compose logs >&2
  echo "smoke: /readyz did not answer 200" >&2
  exit 1
}
start() { compose up --detach --quiet-pull && wait_ready; }
start

if [[ "${mode}" != check ]]; then
  [[ "${mode}" != observe ]] || echo "Grafana: http://127.0.0.1:3000 (admin, admin). The metrics come every 15 s."
  echo "http://127.0.0.1:${main}/readyz and http://127.0.0.1:${admin}/actuator/prometheus. Ctrl-C to stop."
  trap 'exit 0' INT
  compose logs --follow
  exit 0
fi

failed=0
# expect <what> <expected text> <command...>: the output, errors included, must be this text or contain "*text*".
expect() {
  local what=$1 expected=$2 output
  shift 2
  output=$("$@" 2>&1) || true
  # shellcheck disable=SC2053 # the expected text is a pattern
  if [[ "${output}" == ${expected} ]]; then
    echo "ok      ${what}"
  else
    echo "FAILED  ${what}: expected ${expected}, got ${output}" >&2
    failed=1
  fi
}
app() { compose exec -T task-tracker "$@"; }
db() { compose exec -T postgres "$@"; }
sql() { db psql -X -At -U postgres -d tasktracker -c "$1"; }
ports() { docker inspect -f '{{range $k, $v := .NetworkSettings.Ports}}{{range $v}}{{.HostIp}}:{{.HostPort}} {{end}}{{end}}' "$(compose ps -q "$1")"; }
# privileges <service>: capabilities that the first process could ever get (CapBnd), and no-new-privileges.
privileges() { compose exec -T "$1" sh -c "awk '/^(CapBnd|NoNewPrivs)/{print \$2}' /proc/1/status" | xargs; }
# An account of the NAS that looks into the folder, then a container that is given the file itself.
in_folder() { docker run --rm --network none --user "$1" --volume "${project}/secrets:/secrets:ro" --entrypoint cat "${postgres}" "/secrets/$2"; }
as_mounted() { docker run --rm --network none --user "$1" --volume "${project}/secrets/$2:/secret:ro" --entrypoint cat "${postgres}" /secret; }
names() { (shopt -s dotglob && cd "$1" && printf '%s\n' *); }
added_to_project() { grep -vxFf <(names deploy/nas) <(names "${project}") | xargs; }
state_folders() { names "${volumes}" | xargs; }
logs_with() { compose logs 2>&1 | grep -cF -- "$1"; }

expect "project folder: inputs only"              ".env secrets" added_to_project
expect "volumes folder: the state only"           "backups data" state_folders
expect "no start without VOLUMES_DIR"             "*VOLUMES_DIR*missing in .env*" compose --env-file /dev/null config
expect "main port: health"                        200 status "${main}" /healthz
expect "main port: metrics refused"               401 status "${main}" /actuator/prometheus
expect "admin port: metrics"                      200 status "${admin}" /actuator/prometheus
expect "both ports on the loopback address"       "127.0.0.1:${main} 127.0.0.1:${admin} " ports task-tracker
expect "PostgreSQL publishes no port"             "" ports postgres

for service in task-tracker postgres; do
  expect "${service}: no capability, no new privilege" "0000000000000000 1" privileges "${service}"
  expect "${service}: read-only file system"      "*Read-only file system*" compose exec -T "${service}" touch /file
done
expect "application: not root"                    1026 app id -u
expect "PostgreSQL: not root"                     999 db id -u

expect "application reads both secrets"           "64 64" app sh -c 'echo $(wc -c </run/secrets/database-password) $(wc -c </run/secrets/master-key)'
expect "PostgreSQL reads the password"            64 db sh -c 'wc -c </run/secrets/database-password'
expect "PostgreSQL does not get the master key"   "*No such file*" db cat /run/secrets/master-key
expect "folder secrets closed to the application's account" "*Permission denied*" in_folder 1026:100 master-key
# On DSM, the packages are in a group that has the number of PostgreSQL.
expect "folder secrets closed to the group 999"   "*Permission denied*" in_folder 1027:999 database-password
expect "password refused to the group users"      "*Permission denied*" as_mounted 1027:100 database-password
expect "master key refused to PostgreSQL"         "*Permission denied*" as_mounted 999:999 master-key

expect "the application is not a superuser"       "tasktracker|f" sql "SELECT rolname, rolsuper FROM pg_roles WHERE rolname = 'tasktracker'"
expect "the superuser has no password"            t sql "SELECT rolpassword IS NULL FROM pg_authid WHERE rolname = 'postgres'"

# A refused row, sent as the application does: with parameters.
db psql -X -U postgres -d tasktracker >/dev/null 2>&1 <<'SQL' || true
INSERT INTO task (id, user_id, title, status) VALUES (gen_random_uuid(), gen_random_uuid(), $1, 'done') \bind 'Invented title' \g
SQL
expect "the refused row is in the log"            1 logs_with 'violates check constraint'
expect "its title is not"                         0 logs_with 'Invented title'
for secret in database-password master-key; do
  expect "no ${secret} in the log"                0 logs_with "$(app cat "/run/secrets/${secret}")"
done

# An update stops the containers and starts new ones on the same data.
sql "INSERT INTO app_user (id, oidc_subject, display_name) VALUES (gen_random_uuid(), 'invented', 'Invented')" >/dev/null
compose stop >/dev/null 2>&1
# 143: ended by SIGTERM. 137 would mean that Docker had to kill it.
expect "application: clean stop"                  143 docker inspect -f '{{.State.ExitCode}}' "$(compose ps -aq task-tracker)"
expect "PostgreSQL: clean stop"                   0 docker inspect -f '{{.State.ExitCode}}' "$(compose ps -aq postgres)"
compose down >/dev/null 2>&1
as_root "${project}/prepare.sh" >/dev/null
start
expect "data kept by new containers"              1 sql "SELECT count(*) FROM app_user"

# Backup, restore and hourly check, on this instance.
. scripts/smoke-operations.sh

((failed == 0)) || { compose logs >&2; exit 1; }
echo "smoke: ready"
