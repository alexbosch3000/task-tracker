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
| 23 | The entry rules of `domain-rules.md` and `text-entry.md`: late commands, merged sessions, ranges, nearest date, ambiguous labels, key only at the start of a title | Decision of the product owner | |
| 24 | Instants are stored to the millisecond. Only the display shortens them | A lost precision cannot be recovered, a display can change | Rounding to the minute at entry |
| 25 | Planned dates and real dates are separate. The drift is computed | Decision of the product owner | One date that is overwritten when work starts |
| 26 | One field for a title, a description or a planned date, whatever the origin. The tool owns it on a linked task: read-only | One screen for every task. The API lists the read-only fields | Separate local and external fields on the screen |
| 27 | The description of a tool is copied as plain text and never sent back | One format to show, no HTML from outside. Sending plain text would erase the formatting | Keeping three formats |
| 28 | Tools are handled in one way: same key, link and identity fields for all, and an open list of tools | Decision of the product owner. A new tool is one connector, without migration, new contract or new clients | A key for Jira only, a closed list of tools in the schema |
| 29 | The repository is public | Decision of the product owner. CodeQL, secret scanning and signed provenance are free, and the NAS downloads the image without a login. Nothing professional or personal is written in it | Private repository |
| 30 | About 1 GB of RAM is made available on the NAS | Decision of the product owner. What has to stop, if anything, is decided from measures at step 0.4 | Buying memory, a smaller database engine |

## Assumptions

None is open. A1 to A7 were settled on 2026-12-30: see decisions 19 to 23, 29 and 30.
A new one is added here with a number, the person who confirms it and the step before which it is needed.
