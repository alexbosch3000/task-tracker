# Installation on the NAS

Installs, updates and rolls back the personal instance, with Container Manager on DSM 7. One command per step.
Backup, restore and monitoring: [operations](operations.md).
The shared prerequisites (Container Manager, SSH) are in [`tools`](https://github.com/alexbosch3000/tools/blob/main/docs/installation.md).

| Item | Value |
|---|---|
| Project folder, the inputs | `/volume1/docker/projets/task-tracker`: the files below, `.env`, `secrets` |
| Volumes folder, the state | `/volume1/docker/volumes/task-tracker`: `data` (PostgreSQL), `backups` (the dumps). `VOLUMES_DIR` in `.env` |
| Files from this repository | `deploy/nas`: `docker-compose.yml`, `.env.example`, `prepare.sh`, `backup.sh`, `restore.sh`, `check-instance.sh`, `initdb/10-owner.sql` |
| Image | `ghcr.io/alexbosch3000/task-tracker:sha-<commit>`, public, `linux/amd64` |
| Ports | 8085 (clients) and 8086 (administrator), both on `127.0.0.1` of the NAS only |
| Memory limits | 512 MB for the application, 256 MB for PostgreSQL |

`make smoke` runs the same files in an empty folder, in CI and on a PC. What only the NAS can prove is checked below, by hand.

## Install

Before the first step: the package is public (GitHub → Packages → `task-tracker` → Package settings → Change visibility).

1. Read the memory that is left.

   ```bash
   free -m
   ```

   Expected: at least 800 in the column `available`. If there is less, another container has to stop first.

2. Read what each container uses, and keep the result for that choice.

   ```bash
   sudo docker stats --no-stream
   ```

3. Find the account that runs the application.

   ```bash
   id <your-dsm-user>
   ```

   Expected: `uid=1026(...) gid=100(users)`. The number after `uid=` is `PUID`.

4. Check that no account of the NAS has the number of PostgreSQL.

   ```bash
   grep -E '^[^:]*:[^:]*:999:' /etc/passwd
   ```

   Expected: no line. If there is one, stop: this account could read and change the files of the database, in `data`.
   A group with this number is no problem, such as `synopkgs`, the packages of DSM: `prepare.sh` closes `secrets` and `data` to it.

5. Create both folders.

   ```bash
   sudo mkdir -p /volume1/docker/projets/task-tracker /volume1/docker/volumes/task-tracker
   ```

6. Go into the project folder. Every later command runs from there.

   ```bash
   cd /volume1/docker/projets/task-tracker
   ```

7. Choose the version: the full commit id of a `sha-` tag of the package page.

   ```bash
   SHA=<full commit id>
   ```

8. Download the files of this version.

   ```bash
   curl -fsSL "https://github.com/alexbosch3000/task-tracker/archive/${SHA}.tar.gz" | sudo tar -xz --strip-components=3 "task-tracker-${SHA}/deploy/nas"
   ```

9. Check them.

   ```bash
   ls -A
   ```

   Expected: `.env.example  backup.sh  check-instance.sh  docker-compose.yml  initdb  prepare.sh  restore.sh`.

10. Create the settings.

    ```bash
    sudo cp .env.example .env
    ```

11. Set the version.

    ```bash
    sudo sed -i "s/^IMAGE_TAG=.*/IMAGE_TAG=sha-${SHA}/" .env
    ```

12. Set the account, with the number of step 3.

    ```bash
    sudo sed -i "s/^PUID=.*/PUID=<uid>/" .env
    ```

13. Create the folders and the two secrets.

    ```bash
    sudo sh prepare.sh
    ```

    Expected: `created secrets/database-password`, `created secrets/master-key`, then
    `ready: secrets here, data and backups in /volume1/docker/volumes/task-tracker`.

14. Check who can read the secrets.

    ```bash
    sudo ls -lan secrets
    ```

    Expected, with your `PUID` in place of 1026, and no `+` after the rights:

    ```text
    drwx------ ...    0   0 ... .
    -r--r----- 1 1026 999 64 ... database-password
    -r-------- 1 1026   0 64 ... master-key
    ```

15. Check that DSM adds no other right. An access list of DSM is not shown by `ls`, except for the `+`.

    ```bash
    for path in secrets secrets/master-key /volume1/docker/volumes/task-tracker/data; do sudo synoacltool -get "$path"; done
    ```

    Expected: `It's Linux mode`, three times. If it prints a list, stop and note it.

16. Copy the master key into your password manager. Without it, the tokens that the instance stores cannot be read again.

    ```bash
    sudo cat secrets/master-key
    ```

    Expected: 64 characters, 0 to 9 and a to f.

17. Download the images.

    ```bash
    sudo docker compose pull
    ```

    Expected: `Pulled` for both services, without a login.

18. Start.

    ```bash
    sudo docker compose up -d
    ```

    Expected: `postgres` is `Healthy`, then `task-tracker` is `Started`.

19. Check that the instance is ready. The first start can take two minutes: run it again until then.

    ```bash
    curl http://127.0.0.1:8085/readyz
    ```

    Expected: `{"status":"UP"}`.

20. Check that the administrator's paths are closed on the port of the clients.

    ```bash
    curl -s -o /dev/null -w '%{http_code}\n' http://127.0.0.1:8085/actuator/prometheus
    ```

    Expected: `401`.

21. From your PC, not from the NAS, check that the port is closed to the network.

    ```bash
    curl -m 5 http://<address of the NAS>:8085/readyz
    ```

    Expected: an error, `Connection refused` or a timeout.

Then schedule the [backup](operations.md#schedule-the-backup) and the [check](operations.md#schedule-the-check).

After one day, run step 2 again and correct `MEM_LIMIT` and `POSTGRES_MEM_LIMIT` in `.env` if needed.

## Open to the clients, in HTTPS

1. Get a certificate for the host name: Control Panel → Security → Certificate.
2. Create the rule: Control Panel → Login Portal → Advanced → Reverse Proxy → Create.
3. Source: `HTTPS`, the host name, port `443`. Enable HSTS there: the application does not send this header (decision 33).
4. Destination: `HTTP`, `127.0.0.1`, port `8085`. Never create a rule for port 8086.
5. Assign the certificate to the host name: Control Panel → Security → Certificate → Settings.
6. From your PC, over the VPN, check the way in.

   ```bash
   curl https://<host name>/readyz
   ```

   Expected: `{"status":"UP"}`.

7. Check that the administrator's paths stay closed.

   ```bash
   curl -s -o /dev/null -w '%{http_code}\n' -H 'X-Forwarded-Port: 8081' https://<host name>/actuator/prometheus
   ```

   Expected: `401`.

No header has to be added to the rule: the application reads none of the `X-Forwarded-*` headers.

## Update

The instance stops for less than a minute. Clients keep their commands meanwhile.

1. Go into the project folder.

   ```bash
   cd /volume1/docker/projets/task-tracker
   ```

2. Note the version that runs: it is the one to go back to.

   ```bash
   grep ^IMAGE_TAG= .env
   ```

3. Make a backup, and note its path: it is the one to go back to.

   ```bash
   sudo sh backup.sh
   ```

   Expected: `backup: /volume1/docker/volumes/task-tracker/backups/task-tracker_...dump, <size> bytes, <n> dumps kept`.

4. Choose the new version.

   ```bash
   SHA=<full commit id>
   ```

5. Download its files. `.env`, `secrets` and the volumes folder are not touched.

   ```bash
   curl -fsSL "https://github.com/alexbosch3000/task-tracker/archive/${SHA}.tar.gz" | sudo tar -xz --strip-components=3 "task-tracker-${SHA}/deploy/nas"
   ```

6. Read whether this version has settings that `.env` does not have.

   ```bash
   sudo diff .env.example .env
   ```

   Expected: only the values that you changed. Copy a new line into `.env` when there is one.

7. Set the version.

   ```bash
   sudo sed -i "s/^IMAGE_TAG=.*/IMAGE_TAG=sha-${SHA}/" .env
   ```

8. Check the folders and the rights.

   ```bash
   sudo sh prepare.sh
   ```

   Expected: `ready: secrets here, data and backups in ...`. An existing secret is kept.

9. Download the images.

   ```bash
   sudo docker compose pull
   ```

10. Start the new version.

    ```bash
    sudo docker compose up -d
    ```

11. Check that it is ready.

    ```bash
    curl http://127.0.0.1:8085/readyz
    ```

    Expected: `{"status":"UP"}` within two minutes.

12. Check which version runs.

    ```bash
    sudo docker compose images
    ```

    Expected: the new `sha-` tag for `task-tracker`.

## Roll back

Follow the steps of [Update](#update), with the version noted at its step 2 as `SHA`, without the prefix `sha-`.

A version whose `docker-compose.yml` has no `VOLUMES_DIR` (before 2027) looks for the database in the project folder, and would start on an
empty one. For such a version, skip step 5: the files that are there start its image too.

This needs no restore for the version just before: each migration works with the previous version of the code.

To go further back, the database goes back too. Everything done since the backup is lost. At step 10, in place of `sudo docker compose up -d`:

```bash
sudo sh restore.sh --overwrite <path of the dump made before the update>
```

It starts the version of `.env`, which never meets the newer database.

## Restart of the NAS

1. Restart the NAS.

   ```bash
   sudo reboot
   ```

2. Once DSM is back, start nothing. Look at the containers.

   ```bash
   sudo docker ps --filter name=task-tracker
   ```

   Expected: two lines, `Up ... (healthy)`.

3. Check that the instance is ready.

   ```bash
   curl http://127.0.0.1:8085/readyz
   ```

   Expected: `{"status":"UP"}`.

A container that you stopped by hand stays stopped after a restart.

## Troubleshooting

Read the log first: `sudo docker compose logs --tail 50`.

| Symptom | Cause | Fix |
|---|---|---|
| `required variable VOLUMES_DIR is missing a value` | `.env` is older than this version | Copy the line from `.env.example` |
| `Mandatory settings are missing` | A setting is empty in `.env` | Give it a value, then `sudo docker compose up -d` |
| `cannot be read (AccessDeniedException)` | `PUID` changed, or DSM gave its own rights to the file | `sudo sh prepare.sh`, then `sudo docker compose up -d` |
| `password authentication failed` | `secrets/database-password` was replaced after the first start: PostgreSQL keeps the first one | Put the first one back |
| PostgreSQL: `Permission denied` on `/var/lib/postgresql` | `data` belongs to another user | `sudo sh prepare.sh` |
| `task-tracker` restarts in a loop, exit code 137 | Memory limit reached | Raise `MEM_LIMIT` |
| `/readyz` gives 503 | PostgreSQL stopped or is frozen | `sudo docker compose up -d`. The application needs no restart |
