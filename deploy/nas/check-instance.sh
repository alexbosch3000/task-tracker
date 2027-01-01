#!/bin/sh
# Checks the instance: ready, saved, with room on the disk. Run as root by the DSM Task Scheduler every hour.
# One line for each problem, with the action to take, and exit code 1: DSM then sends the output by email.
# The output never holds a task title nor a secret: what the commands answer is not repeated.
set -eu
PATH="${PATH}:/usr/local/bin"
cd "$(dirname "$0")"
[ "$(id -u)" = 0 ] || { echo "check: run it with sudo" >&2; exit 1; }

volumes=$(sed -n 's/^VOLUMES_DIR=\(\/[^[:space:]]*\)[[:space:]]*$/\1/p' .env)
backups="${volumes}/backups"
[ -d "${backups}" ] ||
  { echo "PROBLEM: no folder backups in VOLUMES_DIR of .env. ACTION: correct .env, then sudo sh prepare.sh"; exit 1; }

failed=0
problem() { echo "PROBLEM: $1. ACTION: $2"; failed=1; }

# From inside the container, as its health check. An update or a restore stops the application for a short time: wait
# for READY_TIMEOUT seconds before saying that it is down.
probe() { docker compose exec -T task-tracker wget -q -T 10 -O /dev/null http://127.0.0.1:8080/readyz </dev/null 2>&1; }
end=$(($(date +%s) + ${READY_TIMEOUT:-120}))
until answer=$(probe); do
  if [ "$(date +%s)" -ge "${end}" ]; then
    case "${answer}" in
      *" 503"*) problem "the application does not reach PostgreSQL" \
        "sudo docker compose up -d, then sudo docker compose logs --tail 50 postgres" ;;
      *) problem "the application does not answer" \
        "sudo docker compose up -d, then sudo docker compose logs --tail 50 task-tracker" ;;
    esac
    break
  fi
  sleep 5
done

# shellcheck disable=SC2010 # these names have no special character
last=$(ls "${backups}" | grep '^task-tracker_.*\.dump$' | sort | tail -n 1)
if [ -z "$(find "${backups}" -name 'task-tracker_*.dump' -mmin -1560)" ]; then
  problem "no backup for 26 hours, the last one is ${last:-missing}" "sudo sh backup.sh, and read its message"
fi

used=$(df -P "${volumes}" | awk 'NR == 2 { print $5 + 0 }')
if [ "${used}" -ge 80 ]; then
  problem "the disk is ${used} % full" "make room with Storage Manager. Old images: sudo docker image ls"
fi

[ "${failed}" = 0 ] || exit 1
echo "check: ready, last backup ${last}, disk ${used} % full"
