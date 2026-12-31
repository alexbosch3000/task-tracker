# Task tracker

Track the time spent on each task, with as few taps as possible, from a PC or a phone.

Status: the backend starts, applies its migration and answers its health checks. Its image is ready for the NAS, with its backup, its restore and an hourly check. It has no feature yet. The next step is in [docs/plan.md](docs/plan.md).

| Folder | Content |
|---|---|
| `api/` | OpenAPI contracts: main API and admin API |
| `backend/` | Java service, its image and the database migrations |
| `deploy/nas/` | Docker Compose project for a Synology NAS: [installation](docs/installation.md), [operations](docs/operations.md) |
| `docs/` | Plan, architecture, rules, decisions, external calls |
| `observability/` | Grafana dashboard and Prometheus alert rules: [operations](docs/operations.md#dashboard-and-alerts) |
| `reference/` | Prototype: the Claude widget and its tests |
| `scripts/` | Checks that run on a PC and in CI |

## Check, build and run

```bash
make ci     # everything that CI runs
make help   # each target alone
make run    # ports 8080 and 8081, invented settings, a PostgreSQL that is erased at the end
make smoke  # builds the image, installs the project of the NAS in an empty folder, checks it, saves and restores it. In CI too
make observe  # the application with Grafana and its dashboard on port 3000
node reference/claude-widget/logic.test.mjs reference/claude-widget/widget.js   # prototype, not in CI
```

Needs `make`, Docker with Compose, Java 25, and Node.js 22.13 or later (CI uses the version of `.nvmrc`). PostgreSQL runs in a throwaway container.
The audit runs on Linux x86-64 only, WSL included.
To use another PostgreSQL server: `PGHOST=localhost PGUSER=postgres PGPASSWORD=... scripts/test-db.sh`.

## Configuration

Environment variables. The application stops at once, and names what is missing, if one of the first 7 is not set.

| Variable | Default | Content |
|---|---|---|
| `DATABASE_URL` | mandatory | JDBC address, for example `jdbc:postgresql://postgres:5432/tasktracker` |
| `DATABASE_USER` | mandatory | Owner of the database: it applies the migrations |
| `DATABASE_PASSWORD` | mandatory | Or `DATABASE_PASSWORD_FILE`: path of a file that holds the password alone |
| `MASTER_KEY` | mandatory | Or `MASTER_KEY_FILE`. 64 hexadecimal characters: 32 random bytes. Encrypts the secrets of the instance. Used from step 1.7 |
| `OIDC_ISSUER` | mandatory | Identity provider. Used from step 1.1 |
| `OIDC_CLIENT_ID` | mandatory | Same |
| `ADMIN_SUBJECTS` | mandatory | Subjects that may call the admin API. Same |
| `OTEL_EXPORTER_OTLP_ENDPOINT` | none | Attaches the OpenTelemetry agent. The other `OTEL_*` variables are those of the agent |

When both are set, the file wins over the variable. The variables of the Compose project are in `deploy/nas/.env.example`.

## Endpoints

| Port | Path | Purpose |
|---|---|---|
| 8080 | `/healthz` | The process is alive |
| 8080 | `/readyz` | The database answers. 503 a few seconds after it stops, 200 when it is back, without a restart |
| 8081 | `/actuator/health/liveness`, `/actuator/health/readiness` | The same two, for the administrator |
| 8081 | `/actuator/prometheus`, `/actuator/info` | Metrics, version |

These paths need no token: do not publish port 8081. The `X-Forwarded-*` headers are never read (decision 33). Everything else answers 401 until sign-in exists (step 1.1).
