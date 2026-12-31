#!/bin/sh
# Creates the folders and the two secrets beside this file, with the rights that each container needs.
# Run as root after a change of PUID in .env, or whenever a doubt exists: an existing secret is never replaced.
set -eu
cd "$(dirname "$0")"

[ "$(id -u)" = 0 ] || { echo "prepare: run it with sudo" >&2; exit 1; }
puid=$(sed -n 's/^PUID=\([0-9][0-9]*\)[[:space:]]*$/\1/p' .env)
[ -n "${puid}" ] || { echo "prepare: PUID must be a number in .env" >&2; exit 1; }
postgres=999   # user and group of the image postgres:18

umask 077
mkdir -p data secrets backups

# 64 hexadecimal characters: 32 random bytes.
for name in database-password master-key; do
  if [ ! -s "secrets/${name}" ]; then
    od -An -N32 -tx1 /dev/urandom | tr -d ' \n' > "secrets/${name}"
    echo "created secrets/${name}"
  fi
done

# Only root enters `secrets`: Docker opens the files itself, then each container needs the right to read its own.
# Not the group of PUID: on a Synology NAS, `users` holds every account.
chown 0:0 secrets backups
chmod 700 secrets backups
chown "${puid}:${postgres}" secrets/database-password
chmod 440 secrets/database-password
chown "${puid}:0" secrets/master-key
chmod 400 secrets/master-key

chown "${postgres}:${postgres}" data
chmod 700 data
chmod 755 initdb
chmod 644 initdb/*.sql
echo "ready: data, secrets, backups"
