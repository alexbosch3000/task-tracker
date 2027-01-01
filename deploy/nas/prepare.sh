#!/bin/sh
# Creates the two secrets beside this file, and the folders data and backups in VOLUMES_DIR, with the rights that each container needs.
# Run as root after a change of PUID in .env, or whenever a doubt exists: an existing secret is never replaced.
set -eu
cd "$(dirname "$0")"

[ "$(id -u)" = 0 ] || { echo "prepare: run it with sudo" >&2; exit 1; }
puid=$(sed -n 's/^PUID=\([0-9][0-9]*\)[[:space:]]*$/\1/p' .env)
[ -n "${puid}" ] || { echo "prepare: PUID must be a number in .env" >&2; exit 1; }
volumes=$(sed -n 's/^VOLUMES_DIR=\(\/[^[:space:]]*\)[[:space:]]*$/\1/p' .env)
# Not created here: a typing error would give a second, empty database.
[ -d "${volumes}" ] || { echo "prepare: VOLUMES_DIR must be an existing folder in .env" >&2; exit 1; }
postgres=999   # user and group of the image postgres:18

umask 077
mkdir -p secrets "${volumes}/data" "${volumes}/backups"

# 64 hexadecimal characters: 32 random bytes.
for name in database-password master-key; do
  if [ ! -s "secrets/${name}" ]; then
    od -An -N32 -tx1 /dev/urandom | tr -d ' \n' > "secrets/${name}"
    echo "created secrets/${name}"
  fi
done

# Only root enters `secrets`: Docker opens the files itself, then each container needs the right to read its own.
# Not the group of PUID: on a Synology NAS, `users` holds every account.
chown 0:0 secrets "${volumes}/backups"
chmod 700 secrets "${volumes}/backups"
chown "${puid}:${postgres}" secrets/database-password
chmod 440 secrets/database-password
chown "${puid}:0" secrets/master-key
chmod 400 secrets/master-key

chown "${postgres}:${postgres}" "${volumes}/data"
chmod 700 "${volumes}/data"
chmod 755 initdb
chmod 644 initdb/*.sql
echo "ready: secrets here, data and backups in ${volumes}"
