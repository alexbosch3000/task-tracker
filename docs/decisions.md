# Decisions

Short decision records. A new one goes at the end. A decision that changes gets a new record that names the old one.
All those below were accepted on 2026-12-30.

| # | Decision | Reason | Rejected |
|---|---|---|---|
| 1 | One central backend holds sessions, labels and KPIs | To Do and Planner cannot store work sessions; 4 clients times 3 tools would mean 12 integrations | Each widget calls the tools |
| 2 | Modular monolith, Java and Spring Boot | Known stack, one thing to run. Modules leave room for later features | Microservices, a generic plugin platform |
| 3 | PostgreSQL is the only durable state | Locks, queue and data in one place, one backup | Redis, Kafka |
| 4 | Every change is a command with an id made by the client | Offline entry, no duplicates, audit trail | Classic update endpoints, CRDT, database replication |
| 5 | External tools prevail and are read-only by default | Decision of the product owner | Two-way synchronisation |
| 6 | Writing to a tool needs an approval, planned for lot 5 | Same. The access right itself is read-only until then | Automatic write |
| 7 | To Do is read in full at each run, without delta | Following the lists by delta needs a write permission, which would break decision 5 | Delta query |
| 8 | No webhook | They need a public address, the instance is behind a VPN | Webhooks |
| 9 | A local task is a task without a row in `external_task` | Ownership follows the tables, no special case | A "local" provider |
| 10 | KPIs are views | A corrected session corrects every figure. One simulated year takes 9 MB, the report 18 ms | Stored aggregates |
| 11 | Parallel tasks are allowed, the client says `keep` or `interrupt` | The server must not guess | Automatic interruption |
| 12 | Two figures for a period: total time and real time | Parallel work makes them differ | One figure |
| 13 | A separate admin API on its own port, one declarative configuration | A new instance is set up by a script, and compared with `dryRun` | Editing tables, configuration spread over files |
| 14 | Administrators are listed in the environment | Entra app roles do not work with personal accounts | Entra app roles |
| 15 | One instance per context, personal and professional | Professional data never goes through personal infrastructure | One instance with two spaces |
| 16 | PWA first, then Windows, then Android | One client covers PC and phone. The Claude widget covers Android meanwhile | Native clients first |
| 17 | On Windows: a widget to see and act, Command Palette to type | A Windows widget made of Adaptive Cards documents buttons only, no text entry | A widget alone |
| 18 | VPN access until lot 6 | Smallest exposure | Public address from the start |
| 19 | The personal instance runs on the Synology NAS with Docker Compose, by the conventions of the `tools` repository | The NAS already runs those applications: one way to install, update and back up | Kubernetes on Raspberry Pi |
| 20 | Only the creator of a task approves the changes that go to a tool | Decision of the product owner, for now. `decided_by` is stored, so that another approver stays possible | Delegated approver |
| 21 | Synchronisation every 5 min for To Do and Jira, every 15 min for Planner | Decision of the product owner. Set in the configuration | |
| 22 | PostgreSQL also on the NAS, although the services of `tools` use SQLite there | Same code and migrations as the professional instance, and the database itself refuses overlapping sessions. Cost: a second container, and a dump to schedule | SQLite, as in `family-hub` |

## Assumptions to confirm

| # | Assumption | Confirmed by |
|---|---|---|
| A4 | The new rules: late commands, merged sessions, range typed over a running task, nearest date, ambiguous labels, key only at the start of a title | You, by reading `domain-rules.md` and `text-entry.md` before step 1.2 |
| A6 | The repository stays private. Cost: a registry login on the NAS, and no CodeQL, secret scanning or signed provenance without a paid plan. Public, as `tools`, removes these costs and shows the code | You, before step 0.1 |
| A7 | The NAS has an x86_64 processor (the images of `tools` need one) and about 1 GB of free memory | You, before step 0.4 |

A1, A2, A3 and A5 were settled on 2026-12-30: see decisions 19 to 22.
