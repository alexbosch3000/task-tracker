# Task tracker

Track the time spent on each task, with as few taps as possible, from a PC or a phone.

Status: specification approved, no application code yet. Start with [docs/plan.md](docs/plan.md).

| Folder | Content |
|---|---|
| `api/` | OpenAPI contracts: main API and admin API |
| `backend/` | Database migrations and their test. The application comes in step 0.3 |
| `docs/` | Plan, architecture, rules, decisions, external calls |
| `reference/` | Prototype: the Claude widget and its tests |
| `scripts/` | Checks that run on a PC and in CI |

## Check the specification

```bash
scripts/check-contracts.sh
PGHOST=localhost PGUSER=postgres PGPASSWORD=... scripts/test-db.sh
node reference/claude-widget/logic.test.mjs reference/claude-widget/widget.js
```

Needs Node.js 22 or later and a PostgreSQL server. Checked on 2026-12-30 with PostgreSQL 16.16 and 18.6.
