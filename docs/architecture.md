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
    subgraph compose[Compose project task-tracker]
      app[Service task-tracker: port 8085, admin on 127.0.0.1 port 8086]
      pg[(Service postgres 18: no published port)]
      app --- pg
    end
    conf[File .env: settings, no secret] --- app
    sec[Folder secrets: one file per value] --- app
    sec --- pg
    pg --- data[Folder data]
    sched[DSM Task Scheduler] --- dump[Script backup.sh]
    dump --- pg
    dump -.-> files[Folder backups]:::generated
    files --- hyper[Hyper Backup: copy off the NAS]
  end
  classDef generated stroke-dasharray: 4 4
```

One container of each service. The professional instance can run elsewhere, with the same image (lot 5).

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
