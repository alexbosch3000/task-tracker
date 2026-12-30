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
  mon[Prometheus, Grafana] --- core
```

## 2. Declarative Kubernetes view

```mermaid
flowchart TB
  subgraph overlay[deploy/overlays/personal]
    ing[Ingress: port 8080 only]
    svc[Service]
    dep[Deployment: 1 replica, maxSurge 1]
    cm[ConfigMap: environment]
    sec[Secret: DATABASE_PASSWORD, MASTER_KEY]
    np[NetworkPolicy: port 8081 restricted]
    sts[StatefulSet: postgres 18]
    pvc[PersistentVolumeClaim: SSD]
    cron[CronJob: pg_dump]
  end
  ing --- svc
  svc --- dep
  dep --- cm
  dep --- sec
  np --- dep
  dep --- sts
  sts --- pvc
  cron --- sts
  dep -.-> rs[ReplicaSet]:::generated
  rs -.-> pod[Pods]:::generated
  cron -.-> job[Jobs]:::generated
  classDef generated stroke-dasharray: 4 4
```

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
| `provider` | Port `TaskProvider`, synchronisation, one package per tool | `domain`, `command` |
| `approval` | Outbound changes, lot 5 | `provider` |
| `admin` | Configuration, secrets, jobs, import | all, through their public interface |
| `platform` | Security, encryption, observability | nothing |

A new feature is a new package. It reads the others through their public interface, never through their tables.
