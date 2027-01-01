# Operations on the NAS

Backup, restore and monitoring of the personal instance, once it is installed ([installation](installation.md)). One command per step.

Every command runs from the project folder:

```bash
cd /volume1/docker/projets/task-tracker
```

The dumps are in the volumes folder: `/volume1/docker/volumes/task-tracker/backups`.

| Script, in `deploy/nas` | Run by | Role |
|---|---|---|
| `backup.sh` | Task Scheduler every day, you before an update | Writes a dump in `backups`, removes the old ones |
| `check-instance.sh` | Task Scheduler every hour | Exit code 1 and one line for each problem: DSM sends an email |
| `restore.sh` | You | Replaces the database with a dump |

`make smoke` runs the three scripts in CI and on a PC. What only the NAS can prove is checked here, by hand.

## What a dump holds

The whole database: titles, descriptions, notes, sessions, commands, audit trail. The tokens of the tools are in it too, encrypted with the master key.

| Who | Can read the dumps on the NAS |
|---|---|
| root, and every administrator of DSM through `sudo` | Yes |
| The other accounts of the NAS | No: folder 700, files 600, owner root |
| The application and PostgreSQL | No: the folder is not mounted in their containers |

- Kept: the last 14 days that have a dump, and the last dump of each of the last 8 weeks. About 20 files.
- A file that you rename, for example `before-lot-2.dump`, is never removed by the rotation.
- The time in the name is UTC.
- What is done after the last dump is lost by a restore: up to 24 hours. The clients do not send these commands again.

## Emails of DSM

1. Set the address: Control Panel → Notification → Email.
2. Send the test email from the same page.

   Expected: you receive it. Without it, no problem below is ever reported.

## Schedule the backup

1. Make a first backup by hand.

   ```bash
   sudo sh backup.sh
   ```

   Expected: `backup: /volume1/docker/volumes/task-tracker/backups/task-tracker_<year>-W<week>_<date>T<time>Z.dump, <size> bytes, 1 dumps kept`.

2. Check who can read it.

   ```bash
   sudo ls -lan /volume1/docker/volumes/task-tracker/backups
   ```

   Expected: `drwx------ ... 0 0 ... .`, then `-rw------- 1 0 0 ... task-tracker_...dump`, without a `+` after the rights.

3. Check that DSM adds no other right.

   ```bash
   sudo synoacltool -get /volume1/docker/volumes/task-tracker/backups
   ```

   Expected: `It's Linux mode`. If it prints a list, stop and note it.

4. Create the task: Control Panel → Task Scheduler → Create → Scheduled Task → User-defined script.
5. General: name `task-tracker backup`, user `root`.
6. Schedule: every day at 01:30.
7. Task Settings: enable `Send run details by email`, with your address, and `Send run details only when the script terminates abnormally`.
8. Task Settings, user-defined script:

   ```bash
   sh /volume1/docker/projets/task-tracker/backup.sh
   ```

9. Select the task, then Run.
10. Check that it made a second dump.

    ```bash
    sudo ls /volume1/docker/volumes/task-tracker/backups
    ```

    Expected: two files.

## Schedule the check

1. Run it by hand.

   ```bash
   sudo sh check-instance.sh
   ```

   Expected: `check: ready, last backup task-tracker_...dump, disk <n> % full`.

2. Create a second task, as above: name `task-tracker check`, user `root`.
3. Schedule: every day, first run at 00:15, every hour, last run at 23:15.
4. Task Settings: the same two options for the email, and this script:

   ```bash
   sh /volume1/docker/projets/task-tracker/check-instance.sh
   ```

5. Stop PostgreSQL, to see a real problem.

   ```bash
   sudo docker compose stop postgres
   ```

6. Select the task `task-tracker check`, then Run.

   Expected: within three minutes, an email with
   `PROBLEM: the application does not reach PostgreSQL. ACTION: sudo docker compose up -d, then ...`.

7. Start PostgreSQL again.

   ```bash
   sudo docker compose start postgres
   ```

8. Check that the instance is ready, without a restart of the application.

   ```bash
   curl http://127.0.0.1:8085/readyz
   ```

   Expected: `{"status":"UP"}`.

9. Run the task again. Expected: no email.

Limits: the same email comes every hour until the problem is solved. A NAS that is off sends nothing. The reverse proxy of DSM is not checked.

## Copy the backups off the NAS

In Hyper Backup, create a task:

1. Destination: outside of the NAS.
2. Folder: `docker/volumes/task-tracker/backups` only.
   - Not `data`: a copy of a running database can be unusable.
   - Not `docker/projets`, which holds `secrets`: the master key must not travel with the tokens that it protects.
3. Enable the client-side encryption: the dumps hold the titles of your tasks. Choose it now: it cannot be disabled later, nor its password changed.
4. Copy the password and the key file into your password manager. Without them, this copy cannot be read.
5. Schedule: every day at 03:30, after the backup.
6. Run the task once. Expected: `Success`.

## Restore

What happens to the application:

```mermaid
sequenceDiagram
  participant S as restore.sh
  participant A as task-tracker
  participant P as PostgreSQL
  S->>P: can the dump be read, does the database hold data
  Note over S: refused here, nothing has stopped
  S->>A: stop
  S->>P: fill a new database
  S->>P: exchange the two names, in one transaction
  S->>A: start, Flyway applies the missing migrations
  S->>A: wait for /readyz
```

- The application is stopped during the restore. Clients keep their commands and send them afterwards.
- If anything fails before the exchange, the current database is intact and the application starts again.
- The application creates its tables when it starts. An instance without any row is therefore "empty", and the restore is accepted.
- A database that holds data is replaced only with `--overwrite`. It is then kept as `tasktracker_previous`, until the next restore that replaces data.
- Each restore leaves a row in `admin_event`: `restore-database`, with the name of the dump.

Steps:

1. Choose the dump.

   ```bash
   sudo ls /volume1/docker/volumes/task-tracker/backups
   ```

2. Restore it.

   ```bash
   sudo sh restore.sh /volume1/docker/volumes/task-tracker/backups/<dump>
   ```

   Expected: the number of rows of each table, then `restore: ...<dump> is restored, the application is ready`.

3. Only if the answer is `the current database holds data`, and if you want to replace this data:

   ```bash
   sudo sh restore.sh --overwrite /volume1/docker/volumes/task-tracker/backups/<dump>
   ```

4. Once you are sure, erase the former database. It holds the titles of your tasks too.

   ```bash
   sudo docker compose exec -T postgres dropdb -U postgres tasktracker_previous
   ```

## Prove the restore once, on an empty database

Before step 1.1 of the plan: the instance has no user yet, so the database is empty. This works once: the trace of a restore is a row,
and the next one needs `--overwrite`.

1. Add an invented row.

   ```bash
   sudo docker compose exec -T postgres psql -U postgres -d tasktracker -c "INSERT INTO app_user (id, oidc_subject, display_name) VALUES (gen_random_uuid(), 'invented', 'Invented')"
   ```

   Expected: `INSERT 0 1`.

2. Make a backup.

   ```bash
   sudo sh backup.sh
   ```

3. Note its path.

   ```bash
   DUMP=/volume1/docker/volumes/task-tracker/backups/$(sudo ls /volume1/docker/volumes/task-tracker/backups | tail -n 1)
   ```

4. Try to restore it while the row is there.

   ```bash
   sudo sh restore.sh "${DUMP}"
   ```

   Expected: `restore: the current database holds data, nothing was changed. ...`

5. Remove the row: the database is empty.

   ```bash
   sudo docker compose exec -T postgres psql -U postgres -d tasktracker -c "DELETE FROM app_user WHERE oidc_subject = 'invented'"
   ```

   Expected: `DELETE 1`.

6. Restore.

   ```bash
   sudo sh restore.sh "${DUMP}"
   ```

   Expected: `app_user 1` in the list, then `... is restored, the application is ready`.

7. Check from outside of the script.

   ```bash
   curl http://127.0.0.1:8085/readyz
   ```

   Expected: `{"status":"UP"}`.

8. Remove the invented row again, with the command of step 5. Expected: `DELETE 1`.

## Rebuild on a new NAS

You need a dump, from Hyper Backup, and the master key, from the password manager.

1. Follow [installation](installation.md#install) up to step 13, with the version that was running. A later one works too.
2. Read the master key, without showing it. Paste it, then press Enter.

   ```bash
   read -rs KEY
   ```

3. Write it in place of the new one. The rights of the file do not change.

   ```bash
   printf '%s' "${KEY}" | sudo tee secrets/master-key >/dev/null
   ```

4. Forget it.

   ```bash
   unset KEY
   ```

5. Check its length.

   ```bash
   sudo wc -c secrets/master-key
   ```

   Expected: `64`.

6. Copy the dump into `/volume1/docker/volumes/task-tracker/backups`.
7. Follow the installation from step 14 to the end.
8. [Restore](#restore) the dump. The database is empty: `--overwrite` is not needed.

The password of the database is not in the dump: the new installation has its own.

## Problems reported by email

| Line | Look at | Then |
|---|---|---|
| `the application does not reach PostgreSQL` | `sudo docker compose logs --tail 50 postgres` | `sudo docker compose up -d`. The application needs no restart |
| `the application does not answer` | `sudo docker compose logs --tail 50 task-tracker` | [Troubleshooting](installation.md#troubleshooting) of the installation |
| `no backup for 26 hours` | The message of `sudo sh backup.sh` | `sudo docker compose up -d` if PostgreSQL is stopped. Else make room on the disk |
| `the disk is <n> % full` | Storage Manager, and `sudo docker image ls` | `sudo docker image rm <image>` for the old versions, except the one to go back to |
| `backup: the dump failed` | The line above it | The earlier dumps are intact. Solve the cause, then `sudo sh backup.sh` |
| `backup: the dump cannot be read back` | The disk: Storage Manager | Same |

## Dashboard and alerts

`observability/` holds a Grafana dashboard and Prometheus alert rules. Nothing of it is installed on the NAS: no collector evaluates the alerts
today, and only `check-instance.sh` warns you. To use them, set `OTEL_EXPORTER_OTLP_ENDPOINT` in `.env`, and load the two files in your own Grafana and Prometheus.

On a PC, `make observe` starts the instance with Grafana, Prometheus, Loki and Tempo on `http://127.0.0.1:3000`. The image takes 3.8 GB. The first
points come after two minutes.

| Alert | Meaning | Action |
|---|---|---|
| `TaskTrackerDown` | No metric for 10 minutes | `sudo docker compose ps`, then the log of `task-tracker`. If it runs, look at the collector |
| `TaskTrackerDatabaseLost` | No connection to PostgreSQL for 5 minutes | `sudo docker compose up -d`, then the log of `postgres` |
| `TaskTrackerHighErrorRate` | More than 5 % of answers 5xx for 10 minutes | The lines of level `ERROR` in the log, with their `trace.id` |
| `TaskTrackerSlowRequests` | 95th percentile above 1 s for 15 minutes | Panel "Latency by route", then the traces of that route in "Latest traces" |
| `TaskTrackerHeapAlmostFull` | More than 85 % of the Java heap is still used after a collection | Raise `MEM_LIMIT` in `.env`: half of it goes to the heap (decision 34) |

The names of the metrics are those of the OpenTelemetry agent 2.34. A new major version of the agent can change them: check the dashboard with `make observe`.
