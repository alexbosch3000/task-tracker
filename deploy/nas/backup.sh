#!/bin/sh
# Dumps the database into the folder backups of VOLUMES_DIR, reads the dump back, then removes the old ones.
# Run as root by the DSM Task Scheduler every day, and by hand before an update: docs/operations.md.
# The output can be sent by email: it never holds a task title nor a secret.
set -eu
# The Task Scheduler does not always look for docker where Container Manager puts it.
PATH="${PATH}:/usr/local/bin"
umask 077
cd "$(dirname "$0")"

fail() { echo "backup: $1" >&2; exit 1; }
[ "$(id -u)" = 0 ] || fail "run it with sudo"
volumes=$(sed -n 's/^VOLUMES_DIR=\(\/[^[:space:]]*\)[[:space:]]*$/\1/p' .env)
backups="${volumes}/backups"
[ -d "${backups}" ] || fail "no folder backups in VOLUMES_DIR of .env. Run prepare.sh"
postgres() { docker compose exec -T postgres "$@"; }

# A dump gets its name only once it is complete. Until then no rotation, no restore and no check sees it.
partial="${backups}/partial-$$"
trap 'rm -f "${partial}"' EXIT
trap 'exit 1' HUP INT TERM
# Left by a power cut. Not those of a backup that runs now.
find "${backups}" -name 'partial-*' -mmin +60 -exec rm -f {} +

postgres pg_dump --format=custom -U tasktracker tasktracker </dev/null >"${partial}" ||
  fail "the dump failed, nothing was saved. The earlier dumps are intact"
# Reads every row: `pg_restore --list` accepts a dump that was cut in half.
postgres pg_restore --file=/dev/null <"${partial}" ||
  fail "the dump cannot be read back, nothing was saved. The earlier dumps are intact"
# On the disk before it gets its name: a power cut must not leave a dump that is empty.
sync

# UTC, so that names always sort by date, on the night of the change of time too.
dump="${backups}/task-tracker_$(date -u '+%G-W%V_%Y-%m-%dT%H-%M-%SZ').dump"
mv "${partial}" "${dump}"

# Kept: the last 14 days that have a dump, and the last dump of each of the last 8 weeks. Days without a dump do not count,
# so that a NAS that was off for a month does not lose its old ones. A file with another name is never removed.
# shellcheck disable=SC2010 # these names have no special character
dumps() { ls "${backups}" | grep '^task-tracker_[0-9]\{4\}-W[0-9][0-9]_[0-9T-]*Z\.dump$'; }
dumps | sort -r | awk -F_ '{
  day = substr($3, 1, 10)
  if (!(day in days)) { days[day]; day_count++ }
  last_of_week = !($2 in weeks)
  if (last_of_week) { weeks[$2]; week_count++ }
  if (day_count > 14 && !(last_of_week && week_count <= 8)) print
}' | while read -r old; do rm -f "${backups}/${old}"; done

echo "backup: ${dump}, $(($(wc -c <"${dump}"))) bytes, $(dumps | wc -l | tr -d ' ') dumps kept"
