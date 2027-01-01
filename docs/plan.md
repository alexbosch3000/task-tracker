# Build plan

One step = one Claude Code session = one branch = one pull request. A step starts only when the previous one is merged,
unless its line says otherwise. Each step ends with its "Done when" list, checked by a test or a command, never by a statement.

Status of the design: architecture, contracts and database model are approved (2026-12-30). The entry rules were approved the same day. One
assumption is open: A8 of `decisions.md`, closed during step 1.1.

## Overview

| Lot | Result | Needs from you before it starts |
|---|---|---|
| 0 | An empty backend, deployed, observed, backed up | SSH access to the NAS, a host name with a certificate, reachable over the VPN |
| 1 | Full time tracking with local tasks, from a PC or a phone (PWA) | Entra app registration for sign-in |
| 2 | Personal Microsoft To Do, read-only | To Do client id and secret |
| 3 | Windows widget and keyboard entry | A Windows 11 PC with developer mode and PowerToys |
| 4 | Native Android widget | An Android phone, side loading allowed |
| 5 | Professional instance: Jira, Planner, approvals | Agreement of the company, Jira and Entra app registrations |
| 6 | Claude widget linked to the backend | A public HTTPS address for the MCP endpoint only |

```mermaid
flowchart LR
  l0[Lot 0: foundations] --- l1[Lot 1: core and PWA]
  l1 --- l2[Lot 2: To Do]
  l1 --- l3[Lot 3: Windows]
  l1 --- l4[Lot 4: Android]
  l2 --- l5[Lot 5: Jira, Planner]
  l1 --- l6[Lot 6: Claude widget]
```

Lots 3 and 4 do not depend on each other. They can start as soon as lot 1 is released.
Later lots are described with less detail on purpose. Detail them when the lot before is finished.

## Quality bar (every step)

| Quality | What it means here |
|---|---|
| Security | No secret in Git, logs or answers. Every endpoint denies by default. Dependencies and image scanned in CI |
| Auditability | Every change is a `command` or an `admin_event`. Nothing is updated without a trace |
| Operability | One configuration document, health endpoints, a runbook line for each alert |
| Observability | Structured logs with a trace id, metrics and traces by OpenTelemetry. No task title in any of them |
| Availability | Any instance can stop at any time without losing a command |
| Quality | Tests first for the rules. The contract is checked in CI |
| Frugality | No new component when PostgreSQL can do the job. No speculative code |

---

## Lot 0 - Foundations

### 0.1 Repository and CI
- `Makefile` with the targets of the app contract of `tools` (`install`, `lint`, `test`, `audit`, `build`, `ci`, `run`, `image`, `smoke`). CI calls `make ci` only.
- `make lint` runs `scripts/check-contracts.sh`. `make test` runs `scripts/test-db.sh` against `postgres:18` in Docker: an exception to the app
  contract, which asks for tests without an external service.
- GitHub Actions as in `tools`: actions pinned by commit SHA, minimum `permissions`.
- Dependabot for npm, Docker Compose and Actions. CodeQL and dependency review, as in `tools`. The entries for Java and for the `Dockerfile` come
  with their first file, in steps 0.3 and 0.4: CodeQL fails on a language without code.
- `SECURITY.md`, as in `tools`.
- Settings that only you can change: secret scanning with push protection, private vulnerability reports, and a rule on `main`: a pull request and a green CI.
- Pull request template with the "Done when" list.

Done when: `make ci` passes on a PC and in CI; a deliberately broken contract makes CI fail (shown once in the pull request, then reverted).

### 0.2 Contract to code: technical spike
Goal: decide how Java and TypeScript follow `api/*.yaml`. The risk is OpenAPI 3.1 with `oneOf`, `discriminator`, `const` and `if/then`.
- TypeScript: `openapi-typescript` is already proven on both contracts. Use `--default-non-nullable=false`: without it, a property with a default value
  becomes mandatory in the requests.
- Java: try `openapi-generator` (interfaces and models only). If the generated `Command` types are not clean sealed types, write them by hand,
  and check the running application against the contract in tests (`openapi-request-validator`, formerly `swagger-request-validator`, or `openapi4j`;
  take the one that supports 3.1).

Done when: a short ADR in `decisions.md` gives the choice, with the code that proves it. No other code is kept.

### 0.3 Backend skeleton
Start from the choices of `apps/family-hub` in `tools`: same stack, same NAS.
- Java 25, Spring Boot 4.2, Maven, `JdbcClient` with explicit SQL. One module, packages by feature (see `architecture.md`).
- Types of the contract, settings of the JSON mapper and contract tests: decision 31.
- Flyway, PostgreSQL 18 with Testcontainers, problem details (RFC 9457), ECS JSON logs.
- OpenTelemetry agent attached only when `OTEL_EXPORTER_OTLP_ENDPOINT` is set.
- Two ports: 8080 for `/v1`, `/healthz` and `/readyz`; 8081 for `/admin/v1` and `/actuator`.
- `DATABASE_PASSWORD` and `MASTER_KEY` can be read from files, one value per file.
- Fails at start with a clear message if one of the 7 settings is missing.
- Spring Modulith test for the packages, and a rule: `domain` depends on neither Spring nor JDBC.
- Add `java-kotlin` to the CodeQL matrix and a `maven` entry to `.github/dependabot.yml`.

Done when: `make ci` passes; `/readyz` is down while the database is down, and comes back without a restart.

### 0.4 Image and deployment on the NAS
Follow `docs/installation.md` and `docs/deployment.md` of `tools`. Only the differences are described here.
- Image for `linux/amd64`, not root, read-only file system. Tags `sha-<commit>` and `latest` on GHCR. The scan (Grype) fails on a high finding that has a fix.
  Signed provenance, as in `tools`. You make the package public after its first publication: the NAS then needs no registry login.
- `deploy/nas/docker-compose.yml` and `.env.example`, in the style of `family-hub`: `PUID:PGID`, no capability, `no-new-privileges`, `mem_limit`, log rotation, `unless-stopped`.
- Add the `Dockerfile` (`docker`) and the Compose file of the NAS (`docker-compose`) to `.github/dependabot.yml`.
- Two services: `task-tracker` and `postgres:18`, pinned by digest. PostgreSQL publishes no port. Its data is mounted on `/var/lib/postgresql`: the path changed in version 18.
- Two folders, unlike `tools`: `/volume1/docker/projets/task-tracker` for the inputs (Compose file, scripts, `.env`, `secrets`),
  `/volume1/docker/volumes/task-tracker` for the state (`data`, `backups`). No secret in `.env`.
- `HOST_PORT` 8085, since `tools` uses 8080 to 8084. The admin port is published on `127.0.0.1:8086` only: admin scripts run on the NAS, over SSH.
- HTTPS by the DSM reverse proxy, for port 8085 only.
- Memory: start with 512 MB for the application and 256 MB for PostgreSQL. Before the installation, run `free -m` and `sudo docker stats --no-stream`:
  you decide from these figures whether another container has to stop. Measure again after one day, then correct the limits.

An update stops the instance for a short time. Clients keep their commands meanwhile and send them again.

Done when: CI starts the Compose project on an empty folder and gets a ready instance. The part that needs the NAS is checked at the end of step 0.5.

### 0.5 Backup and monitoring
- Three scripts in `deploy/nas`, the folder that the installation and each update download: they always have the version of the image.
- `backup.sh`: `pg_dump` inside the PostgreSQL container, run every day by the DSM Task Scheduler. 14 daily and 8 weekly copies kept.
- Hyper Backup copies the `backups` folder off the NAS. The `data` folder is not a backup: a copy of a running database can be unusable.
- `MASTER_KEY` is kept in a password manager, not in `backups`. Without it, the stored tokens cannot be read and each account is connected again.
- `restore.sh`. `make smoke`, already a required check, restores a dump and compares row counts.
- `check-instance.sh`: `/readyz`, last backup under 26 h old, disk under 80 % full. Run every hour by the Task Scheduler, which sends an email when it fails.
- Dashboard and alert rules kept as files, as in `family-hub`. No monitoring stack is installed for this step.

Done when: you ran a restore on an empty database once, from the runbook, on the NAS; stopping PostgreSQL gives an email.
From step 0.4, with `installation.md`: you installed the instance on the NAS, updated it, went back to the earlier `sha-` tag, and it came back alone after a restart of the NAS.

---

## Lot 1 - Core

### 1.1 Sign-in and users
- Resource server: signature, issuer, audience, expiry and scope `access_as_user` checked (decision 43).
- Allowed accounts: `ADMIN_SUBJECTS`, plus `USER_SUBJECTS`, which is optional (decision 42). Another account gets 401 and creates no row.
- A user row is created at the first allowed call on `/v1`.
- `GET /me`. Without it, no operation returns the data of a user, and the isolation between two users cannot be proved.
- `ADMIN_SUBJECTS` opens `/admin/v1`. Entra app roles are not used: they do not work with personal accounts.
- `docs/setup-entra.md`: the registration, step by step. `scripts/check-sign-in.mjs` shows what a real token holds (assumption A8).

Done when: tests cover a missing, expired, wrong-issuer and wrong-audience token, a token without the scope and an account that is not
allowed; a user never reads the data of another one.

### 1.2 Domain: sessions
Pure Java, no Spring. Rules in `domain-rules.md`, section 1.
- Start with `keep` or `interrupt`, pause, finish, cancel, reopen, add, correct and remove a session.
- Merge of overlapping sessions of one task. Shared edge between a task and the one that it interrupted.

Done when: every rule has a named test; a property-based test (jqwik) plays random commands and checks that sessions of one task never overlap and that no work time is negative.

### 1.3 Domain: typed text
Rules and cases in `text-entry.md`. Reference: `reference/claude-widget/widget.js`, function `read`.

Done when: every line of the case tables is a test, and passes in winter time, in summer time and on the two nights of the change.

### 1.4 Commands
`POST /commands`, `GET /commands`, `PUT /commands/{id}/dismissal`, `/devices`, `PUT /me`.
- One transaction per command: the `command` row, the change, nothing else. Duplicate detected by the primary key.
- Order: effective time, then `sequence`. Clock drift above 2 min gives a warning.

Done when: the same batch sent twice, or sent to two instances at once, gives one result; an instance killed in the middle of a batch loses nothing after the client sends it again.

### 1.5 Reading
`GET /state` with ETag, `GET /tasks`, `GET /tasks/{id}`.

Done when: a state with 200 open tasks answers under 100 ms at the 95th percentile on the NAS; an unchanged state gives 304.

### 1.6 Reports
`GET /reports/time`, `GET /reports/tasks`.
- Days are cut in the user's time zone.

Done when: the examples of `domain-rules.md`, sections 3 and 4, are tests, with a session over midnight and one over a change of time.

### 1.7 Admin API
Everything marked `x-lot: 1` in `openapi-admin.yaml`, and `GET /export`.
- Secrets: AES-256-GCM, key id stored, key taken from `MASTER_KEY`. Job `reencrypt-secrets`.
- `scripts/setup-instance.sh`: applies a configuration file and the secrets, then prints the checks.

Done when: a new instance goes from an empty database to `ready: true` with the script alone; export from one instance and import into another gives the same reports; no secret appears in an answer, a log or `admin_event` (tested).

### 1.8 PWA: shell and main screen
TypeScript, React, Vite. Sign-in with PKCE. Current task with a running clock, other tasks, one button to start by label.
- Order of work: main screen first, then the rest. The measure is the number of taps, as in the Claude widget.

Done when: start by label 1 tap; pause, resume, finish 1 tap; new task 2 taps and the text (Playwright counts them); Lighthouse accessibility 95 or more.

### 1.9 PWA: offline queue
IndexedDB queue, Background Sync where it exists, else at opening and when the network returns.
- Counter of waiting commands. Encrypted queue: explain in an ADR what it protects against in a browser, and what it does not.

Done when: Playwright creates, pauses and finishes a task without network, reloads the page, goes back online, and the server state is right.

### 1.10 PWA: detail, review and reports
Task detail with corrections by 5 and 30 min, typed times, labels. List "to review". Reports with total time and real time side by side.
- Planned and real dates side by side, with the drift. Display rules in `domain-rules.md`, section 5.
- Description in the detail. A field owned by a tool shows a lock and the name of the tool (lot 2).
- Parallel work: warning that does not block, with "keep both" and "interrupt the first".
- Keyboard: one key for each main action, list shown with `?`.

Done when: every operation of lot 1 has a screen or a written reason; the whole main screen works by keyboard.

### 1.11 Release 1.0
- Two-instance test in CI: alternate requests, kill one instance, compare the result. The NAS runs a single instance: this test protects
  the stateless rule, for the professional instance.
- Security review of the whole lot against OWASP ASVS level 1. Runbook complete.
- You use it for one working week before lot 2 is detailed.

Done when: no open defect of the week loses or falsifies time.

---

## Lot 2 - Microsoft To Do (personal)

- 2.0 Move `V2__providers.sql` to `migration/`. Check it on a copy of the real database.
- 2.1 Port `TaskProvider` and its declaration (`domain-rules.md`, section 2), a fake provider, and contract tests that every connector must pass.
  An `ArchUnit` rule: no tool is named outside its own package.
- 2.2 OAuth: authorization, callback, encrypted tokens, refresh under a row lock.
- 2.3 Synchronisation engine: due sources, ShedLock, back-off, full read and "missing" rule, freshness.
- 2.4 To Do connector, read-only (`Tasks.Read`), tested with WireMock on recorded answers without personal data.
- 2.5 Typed keys, pasted links and `task_alias`, for every tool: a task created offline that already exists.
  A wrong link can be undone. The command for it is specified at the start of this step.
- 2.6 PWA: connect, choose the lists, freshness, external status beside the work status.
- 2.7 Real account: close every "to confirm" of `external-apis.md` for To Do. Do immutable identifiers keep the id of a task that moves to another list?

Done when: the token held by the application is refused by Microsoft for a write; one day of real use shows no wrong "missing" mark; the fake provider was added
without a migration, a change of the contract or a change of the PWA.

## Lot 3 - Windows

- 3.1 .NET solution: client library (sign-in, SQLite queue, API client), tests on Linux.
- 3.2 Widget provider (Windows App SDK, Adaptive Cards): current task, pause, resume, finish.
- 3.3 PowerToys Command Palette extension: typed entry, global shortcut.
- 3.4 MSIX package, built by a `windows-latest` runner. Installation page for developer mode.

Claude Code in the cloud runs on Linux: it writes this code and compiles the library, but cannot run the widget. You test each step on your PC,
or you use Claude Code locally on Windows for this lot.

## Lot 4 - Android

- 4.1 Kotlin client library: sign-in, Room queue, WorkManager.
- 4.2 Glance widget: small, wide, tall, large, as in the Claude widget.
- 4.3 Entry screen: opens on the keyboard, closes by itself after sending.
- 4.4 Quick Settings tile: pause and resume.
- 4.5 Signed APK by CI. Optional: share sheet.

## Lot 5 - Professional instance

- 5.0 Written agreement of the company on where the data is stored, descriptions of issues included. Nothing starts without it.
- 5.1 Second instance, own database, own keys, same image. Its host is chosen here. On Kubernetes: Kustomize, one replica, `maxSurge: 1`.
- 5.2 Jira connector. Incremental read with a 10 min overlap, single read by `id` when an issue leaves the query.
- 5.3 Planner connector.
- 5.4 Move `V3__outbound_changes.sql`. Approvals: propose, decide, send, stale, failed. Only the creator of the task decides.
- 5.5 Time sent to Jira, approved once a day.

## Lot 6 - Claude widget

- 6.1 MCP endpoint with OAuth on its own public host name, limited to `sendCommands` and `getState`.
- 6.2 New version of the widget that uses it. Its saved data is erased by this change: import it first.

---

## How to work with Claude Code

1. Merge this content into `main`.
2. Install the Claude GitHub App on the repository, so that cloud sessions can read it.
3. Environment of the cloud sessions: network access "Limited" with "Allow package managers", and these lines in the setup script:
   ```bash
   apt-get update -qq && apt-get install -y -qq openjdk-25-jdk-headless \
     && echo 'JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64' >/etc/mavenrc
   ```
   Java 21 is the version already installed there, and `JAVA_HOME` points to it. Without `/etc/mavenrc`, Maven keeps using Java 21. For lot 4 also add the Android SDK, and allow `dl.google.com`.
4. Cloud sessions cannot reach the NAS. They write the files and the commands, you run them there and paste the output.
5. For each step, open a new session in Plan mode with the prompt below. Read the plan, then let it work.
6. Read the pull request against its "Done when" list. Merge it yourself.

```text
Read CLAUDE.md, then step <N> of docs/plan.md and the documents that it names.
Do this step only. Propose your plan first, with the open questions and the tests that will prove "Done when".
If a contract, the schema or a rule has to change, stop and say why before you change it.
```

Do not give the whole plan as one task. The review would come too late to correct a wrong choice.
