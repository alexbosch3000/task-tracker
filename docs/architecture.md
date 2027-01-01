# Architecture

Conventions: `---` is a functional relationship. A dotted line is an implicit generation or an annotation. Generated objects have a dotted border.

## 1. Product and operations view

```mermaid
flowchart TB
  pwa[PWA] --- api
  win[Windows widget and Command Palette] --- api
  android[Android widget] --- api
  claude[Claude widget] --- mcp[MCP endpoint, lot 6]
  mcp --- api[Main API /v1]
  admin[Administrator or script] --- adminapi[Admin API /admin/v1]
  api --- core[Backend: rules, sessions, reports]
  adminapi --- core
  core --- db[(PostgreSQL)]
  core --- todo[Microsoft To Do]
  core --- jira[Jira]
  core --- planner[Microsoft Planner]
  mon[Metrics and traces, optional] --- core
```

## 2. Declarative view: Docker Compose on the Synology NAS

```mermaid
flowchart TB
  ghcr[GHCR: image by sha tag] --- app
  subgraph nas[Synology NAS, DSM 7]
    proxy[DSM reverse proxy: HTTPS] --- app
    script[Administrator over SSH] --- app
    subgraph project[Project folder: the inputs]
      conf[File .env: settings, no secret]
      prep[Script prepare.sh] -.-> sec[Folder secrets: one file per value]:::generated
      dump[Script backup.sh, every day]
      check[Script check-instance.sh, every hour]
      restore[Script restore.sh, by hand]
    end
    subgraph volumes[Volumes folder: the state]
      data[Folder data]
      files[Folder backups]:::generated
    end
    subgraph compose[Compose project task-tracker]
      app[Service task-tracker: 127.0.0.1 port 8085, admin on 127.0.0.1 port 8086]
      pg[(Service postgres 18: no published port)]
      app --- pg
    end
    conf --- app
    sec -- password and master key --- app
    sec -- password --- pg
    pg --- data
    sched[DSM Task Scheduler] --- dump
    sched --- check
    dump --- pg
    dump -.-> files
    files --- hyper[Hyper Backup: encrypted copy off the NAS]
    files --- restore
    restore --- pg
    check --- app
    check --- files
    check -.-> mail[Email, if there is a problem]:::generated
  end
  classDef generated stroke-dasharray: 4 4
```

One container of each service. The professional instance can run elsewhere, with the same image (lot 5).
Installation, update and rollback: `installation.md`. Backup, restore and monitoring: `operations.md`.

The project folder is `/volume1/docker/projets/task-tracker`, the volumes folder `/volume1/docker/volumes/task-tracker` (`VOLUMES_DIR`).
Only the volumes folder changes while the instance runs.

| File | Owner and rights | Read by |
|---|---|---|
| Folder `secrets` | root, 700 | No account of the NAS. Docker opens the files for the containers |
| `secrets/database-password` | `PUID`, group 999, 440 | Both containers. The group 999 of the NAS is stopped by the folder only |
| `secrets/master-key` | `PUID`, 400 | The application |
| Folder `data` | 999, 700 | PostgreSQL |
| Folder `backups` | root, 700, files 600 | The three scripts and Hyper Backup, which run as root. The dumps hold the titles of the tasks |

## 3. Mechanism view

Path of a command:

```mermaid
sequenceDiagram
  participant C as Client
  participant Q as Queue on the device
  participant B as Any backend instance
  participant P as PostgreSQL
  C->>Q: tap, with its time
  Q-->>C: display changes at once
  Q->>B: POST /commands (batch)
  B->>P: one transaction per command: command row and change
  P-->>B: duplicate, applied or to review
  B-->>Q: results and new state
  Q->>Q: remove the commands that have an outcome
```

Synchronisation of a source:

```mermaid
flowchart LR
  due[Source due] --- lock[Lock in the database]
  lock --- read[Read every page of the tool]
  read --- cmp[Compare with external_task]
  cmp --- write[Write differences, then the position]
  read -.-> fail[Failure: copy kept, back-off]:::generated
  classDef generated stroke-dasharray: 4 4
```

One application, two ports:

```mermaid
flowchart LR
  c[Clients] --- p1[Port 8080: /v1, /healthz, /readyz]
  a[Administrator, metrics] --- p2[Port 8081: /admin/v1, /actuator]
  p1 --- s[One list of open paths for each port, the rest is refused]
  p2 --- s
  s --- app[Controllers of the packages]
  app --- pool[Pool: 5 s at most for a query]
  mig[Flyway, at the start: no time limit] --- pg[(PostgreSQL)]
  pool --- pg
```

| Situation | Behaviour |
|---|---|
| Database absent at the start | Wait of 31 s, then the process stops with a message. The container is started again by Docker |
| Database that stops or freezes later | `/readyz` gives 503 within seconds, `/healthz` stays at 200 |
| Image older than the schema | It starts, with a warning: each migration works with the previous version of the code |
| Restore of a dump | The application is stopped. The dump fills a new database, which takes the name of the current one in one transaction |
| `X-Forwarded-*` headers | Never read. The port of the socket tells the main API from the admin one |
| Request without the OpenTelemetry agent | The application creates the trace id: same place in the logs and in `traceId` |

## Packages of the backend

| Package | Content | May depend on |
|---|---|---|
| `domain` | Sessions, typed text, figures. Pure Java | nothing |
| `command` | Ordering, duplicates, outcomes | `domain` |
| `task` | State, search, detail | `domain` |
| `report` | Reports | `domain` |
| `provider` | Port `TaskProvider`, synchronisation, one package per tool. The rest of the code never names a tool | `domain`, `command` |
| `approval` | Outbound changes, lot 5 | `provider` |
| `admin` | Configuration, secrets, jobs, import | all, through their public interface |
| `platform` | Security, encryption, observability | nothing |

A new feature is a new package. It reads the others through their public interface, never through their tables.
`ModularityTest` checks this table: a new package declares what it may use in its `package-info.java`.
