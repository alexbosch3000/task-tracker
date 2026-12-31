# Task tracker

Personal time tracking. A central backend stores work sessions; several clients send commands to it; external tools (To Do, Jira, Planner) own their tasks.
One user today, a second separate instance for professional use later.

## Read first

| Question | Source of truth |
|---|---|
| What to do now | `docs/plan.md`, one step at a time |
| API | `api/openapi.yaml`, `api/openapi-admin.yaml` |
| Data | `backend/src/main/resources/db/migration/`, later lots in `db/planned/` |
| Business rules | `docs/domain-rules.md`, `docs/text-entry.md` |
| Why it is so | `docs/decisions.md` |
| Structure | `docs/architecture.md` |
| External calls | `docs/external-apis.md` |
| Installation, backup, restore, alerts | `docs/installation.md`, `docs/operations.md` |
| Shared conventions, NAS, reference code | Public repository [`alexbosch3000/tools`](https://github.com/alexbosch3000/tools): `docs/development/app-contract.md`, `docs/installation.md`, `docs/deployment.md`, `apps/family-hub`. Where it differs from this repository, this one wins |

`reference/claude-widget/` is a working prototype. Take its rules and its number of taps, not its code structure. Where it differs from `docs/`, `docs/` wins.

## Rules that must not be broken

1. Every change of a task or a session goes through a command. No other write path.
2. No durable state outside PostgreSQL. Two instances can run at the same time, always.
3. External tools prevail. Their fields are read-only here. Nothing is sent to them without a recorded approval.
4. Entry is permissive: past and future times, unknown labels and parallel tasks are accepted. A command that cannot be applied goes to "to review", it is never dropped.
5. KPIs are computed, never stored.
6. No task title, token or secret in logs, metrics, traces or error messages.
7. No Redis, Kafka or other component without a new decision in `docs/decisions.md`.
8. A migration that was merged is never edited. Each migration works with the previous version of the code too.
9. The contract changes before the code, in its own commit.
10. No AI feature unless it is explicit, optional and off by default.

## Way of working

- One step of the plan per branch and pull request. Do not start the next one.
- Write the failing test first for a business rule or a defect.
- Unclear or contradictory? Stop and ask one precise question. Do not guess.
- An idea outside the step goes to `docs/backlog.md`, not into the code.
- Conventional Commits in English, with the reason when it is not obvious.
- Code, comments and documentation in English. Texts shown to the user in French.
- Simple hyphen only, no em dash or en dash.
- This repository is public. Never write a company name, a real task title, a real account, an internal address or a host name. Test data is invented.

## Commands

```bash
make ci     # install, lint, test, audit, build. CI runs it, then `make smoke`. Needs Docker, Node.js and Java 25
make smoke  # builds the image, then installs deploy/nas in an empty folder and checks it: hardening, backup, restore, hourly check
make observe  # the application with Grafana and its dashboard on port 3000, until Ctrl-C
make lint   # both OpenAPI files and their examples, then Checkstyle
make test   # test-db: all migrations and the rules of the model. test-backend: the Java tests. PostgreSQL 18 in Docker
make build  # backend/target/task-tracker.jar
make run    # the application on ports 8080 and 8081, with a PostgreSQL that is erased at the end

backend/mvnw -f backend/pom.xml test -Dtest=ReadinessTest   # one test class
```

In a cloud session the Docker daemon is stopped: start `dockerd` in the background first.

## Definition of done

Tests prove each "Done when" line. CI is green. Documentation and contract match the code. The pull request says what was not tested.
