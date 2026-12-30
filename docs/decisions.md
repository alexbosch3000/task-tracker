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

## Assumptions to confirm

| # | Assumption | Confirmed by |
|---|---|---|
| A1 | The personal instance runs on the Raspberry Pi cluster (k0s, arm64) | You, before step 0.4 |
| A2 | The only approver is the user | You, before lot 5. The model allows another user |
| A3 | Intervals: To Do and Jira 5 min, Planner 15 min | Use, after lots 2 and 5 |
| A4 | The new rules: late commands, merged sessions, range typed over a running task, nearest date, ambiguous labels, key only at the start of a title | You, by reading `domain-rules.md` and `text-entry.md` before step 1.2 |
