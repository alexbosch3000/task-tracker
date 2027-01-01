# Decisions

Short decision records. A new one goes at the end. A decision that changes gets a new record that names the old one.
Accepted on 2026-12-30, unless the record gives another date.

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
| 31 | Java types of the contract are written by hand and compared with it in tests. TypeScript types are generated. [Details](#decision-31-from-contract-to-code) | openapi-generator loses the fields of `create-task` without a warning. One mechanism for all Java types, no generator in the build | openapi-generator, openapi4j, a contract generated from the code, `Optional` for the fields of `update-task` |
| 32 | `make audit` checks the Java dependencies with OSV-Scanner 2.8.1, on the CycloneDX list of what is shipped. Limit: high, as for npm | No account, and it fails when the vulnerability database cannot be reached. Cost: its version is updated by hand, Dependabot does not see it | The OSS Index plugin of `family-hub`: it needs an account, and gave `BUILD SUCCESS` without reaching its server. OWASP `dependency-check`: a copy of the whole NVD database on each machine |
| 33 | On the NAS, both ports are published on `127.0.0.1` only. The application never reads `X-Forwarded-*` nor `Forwarded`. [Details](#decision-33-behind-the-reverse-proxy) | HTTPS is the only way in: no token crosses the local network in clear. Nothing needs these headers, and any client can write them | A port open on the local network, as in `family-hub`; `native` or `framework` headers of Spring Boot |
| 34 | Half of the memory limit goes to the Java heap: 256 MB of 512. [Measures](#decision-34-memory) | At 75 %, the kernel kills the container as soon as the heap is full | 75 %, two values depending on the agent |
| 35 | PostgreSQL runs as its own user, without a capability. The application owns its database without being a superuser | An injection or a stolen password gives neither the files nor the programs of the server. The first superuser of a server can never lose this right: to decide before the first installation | `POSTGRES_USER: tasktracker`, which makes a superuser |
| 36 | The image that is published is the one that was checked and scanned: a second job of CI pushes the saved file | A new build can differ from the one that was checked. Only this job may write | A second build at the time of the push, as in `tools` |
| 37 | Backup on the NAS: `pg_dump` every day by `deploy/nas/backup.sh`, run by the DSM Task Scheduler. 14 days and 8 weeks kept. Up to 24 h of work can be lost | No component to run. An invented database of 118 MB (50,000 tasks, 150,000 sessions, 200,000 commands) gives a dump of 16 MB in 1.4 s | Continuous archiving (pgBackRest): minutes lost at most, but one more component to run and to update. A copy of `data`: unusable while PostgreSQL runs |
| 38 | A restore fills a new database, then exchanges the names. It is written in `admin_event` with the action `restore-database` | The current database is intact until the end. A restore changes the data outside of a command: it needs a trace. This action is not an `operationId` of the admin API, unlike what the comment of `V1__core.sql` says: the contract and the schema accept it | A restore into the current database. A trace in a file, outside PostgreSQL |
| 39 | `check-instance.sh` is the only alert today. It looks at `/readyz` from inside the container | The email of DSM needs no monitoring stack. The health check of the image does the same, so that no tool of the NAS is needed. Cost: it does not see the reverse proxy of DSM, nor a NAS that is off | A monitoring stack on the NAS |
| 40 | `make observe` runs `grafana/otel-lgtm` on a PC, as in `family-hub`. `make smoke` runs the scripts of the NAS in `docker:cli` | The dashboard can be opened and checked. The scripts need root and docker: this image gives both without `sudo`. Cost: the version of `docker:cli` is updated by hand | Files that nobody can open. `sudo` on the PC |
| 41 | On the NAS, the inputs are in `docker/projets/task-tracker` and the state in `docker/volumes/task-tracker`, which `VOLUMES_DIR` gives. Without this variable nothing starts | The layout of this NAS. One folder to copy for the backups, one that only an update changes. A default value could start PostgreSQL on an empty folder. Cost: `tools` keeps one folder for each application | One folder, as in `tools`. Named volumes of Docker: no folder to see, nor to give to Hyper Backup |
| 42 | The accounts that may sign in are listed in the environment: `ADMIN_SUBJECTS`, plus `USER_SUBJECTS`, comma-separated and optional. Another account gets 401 and creates no row. Completes decision 14. 2027-01-01 | Every personal Microsoft account has the same issuer: a correct token tells who calls, not that they may. Not 403: on `/v1` it means a revoked device, and the client then clears its queue | Any correct token. A table of users to invite: one more operation to write, for one user |
| 43 | One Entra registration for the API and all its clients, one issuer for each instance. The scope `access_as_user` is mandatory. Checked by Spring Security. 2027-01-01. [Details](#decision-43-checks-of-a-token) | One registration to create and keep. An ID token then has the same audience as an access token: only the scope tells them apart | A registration for each client. The issuer `common`. Our own code to check a signature |
| 44 | When the identity provider cannot be reached, the application still starts and is ready. A call with a token gives 503. 2027-01-01 | With 401, the clients would ask the user to sign in again, for nothing. The instance itself works: a restart would change nothing | 401. `/readyz` down |
| 45 | The display name comes from the claim `name`, cut to the 80 characters of the contract. Without it, a neutral text. 2027-01-01 | Nothing needs the email address: it is not stored | The email address, or the part before the `@` |

## Decision 31: from contract to code

| Need | Choice |
|---|---|
| TypeScript types | `openapi-typescript` 7.13.0 with `--default-non-nullable=false`, for both contracts |
| Java types | Records written by hand, `Command` is a sealed interface |
| Is the application true to the contract? | `openapi-request-validator` 3.0.0 (the new name of `swagger-request-validator`), in tests only |
| Did a type miss a field of the contract? | A test compares the components of each record, and those that are mandatory, with its schema |

```java
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
public sealed interface Command {

    @JsonTypeName("create-task")
    record CreateTask(@NotNull UUID id, @NotNull @Min(1) Long sequence, @NotNull UUID taskId, @NotNull OffsetDateTime occurredAt,
                      OffsetDateTime effectiveAt, @NotNull @Size(min = 1, max = 500) String text, @NotNull Boolean start,
                      OtherRunningTasks otherRunningTasks) implements Command {
        @JsonIgnore
        @AssertTrue(message = "otherRunningTasks is required when start is true")   // the if/then of the contract
        public boolean isOtherRunningTasksGiven() {
            return !Boolean.TRUE.equals(start) || otherRunningTasks != null;
        }
    }

    @JsonTypeName("update-task")   // undefined: absent, no change. of(null): erased by the user
    record UpdateTask(/* the 5 common fields */ JsonNullable<@NotNull @Size(min = 1, max = 500) String> title,
                      JsonNullable<@Size(min = 1, max = 500) String> key /* ... */) implements Command {}
}
```

- No `@JsonSubTypes`: Jackson 3 finds the types of a sealed interface.
- `JsonNullable` comes from `jackson-databind-nullable` 0.2.13. Spring Boot finds its module without a declaration.
- A `switch` without `default` stops the build when a type is missing.

### Settings that the backend needs

| Setting | Without it |
|---|---|
| `DateTimeFeature.ADJUST_DATES_TO_CONTEXT_TIME_ZONE` off | `occurredAt` is moved to UTC, and `@9h15` is read with the wrong offset |
| `DeserializationFeature.ACCEPT_FLOAT_AS_INT` off | A sequence of 42.5 becomes 42 |
| `MapperFeature.ALLOW_COERCION_OF_SCALARS` off | A sequence of `"42"` is accepted |
| `spring.jackson.default-property-inclusion: non_null` | Absent fields are sent as `null`, which the contract refuses |
| `type` of a problem set to `about:blank` when empty | Spring leaves it out, the contract requires it |
| Validator: `validation.schema.additionalProperties` ignored | Every command is refused, because of `allOf` |
| Validator: `validation.request.body.schema.discriminator.oneOf.no_match_found` ignored, and the same key for `response` | Every command is refused: defect of version 3.0.0. `oneOf` and `const` still check the type |

### Why not the other tools

- `openapi-generator` 7.29.0, generator `spring`, 7 sets of options. `CreateTask` never has `text`, `start` and `otherRunningTasks`: an `if/then` beside
  `properties` hides them. The sealed types do not compile, since `const` changes the type of `getType()`. An equivalent notation in the contract
  brings the fields back, but still does not compile: the contract does not have to change.
- `openapi4j`: archived, OpenAPI 3.0 only. `Kappa`, its successor for 3.1, is the next one to try if the validator is abandoned.
- `Optional`: an absent field is read as erased. A client that changes a title would erase the key, the note and the dates.
- A contract generated from the code, as in `family-hub`: the contract comes first here.

### Limits

- TypeScript has no `if/then`: a `create-task` with `start: true` and no `otherRunningTasks` compiles. The server refuses it.
- The application reads two wrong values as "absent", where the contract refuses them: `null` for `effectiveAt`, `""` for a planned date or a link.
- A field that is in an answer but not in the contract is not refused by the validator. The comparison of the records finds it.
- The proof used `MockMvc`: the whole application, without a network port.

Proof: commit `13e3e70c7a`, folder `spike`, removed since. `git checkout 13e3e70c7a && spike/run.sh` runs it again. It needs Java 25, Maven and Node.js.

## Decision 33: behind the reverse proxy

| Need | Answer |
|---|---|
| Tell the admin port from the main one | `AdminPort` reads the port of the socket. No header can change it, whatever the setting: tried with the three strategies of Spring Boot |
| Address of the client | Not used: no table and no log line holds it |
| `Strict-Transport-Security` | Sent by the reverse proxy of DSM. The application only sees HTTP |
| Public address, for the OAuth return address (step 2.2) | A setting, to add then. A header would let a client choose where the user is sent |

- The setting `forward-headers-strategy: none` is written, because Spring Boot trusts these headers by itself on Kubernetes (lot 5).
- Limit: with a Docker Engine older than 28, a machine of the same network segment can reach a port published on `127.0.0.1`
  ([Docker documentation](https://docs.docker.com/engine/network/port-publishing/)). The admin port then shows health, version and metrics. The rest needs a token.

## Decision 34: memory

Measured on 2026-12-31 with the image of step 0.4: limit of 512 MB without swap, heap filled at the start (`AlwaysPreTouch`), then 50 connections
on the health, metrics and refused paths.

| Heap | Without the agent | With the agent |
|---|---|---|
| 75 % | killed | killed |
| 65 % | 490 MB | |
| 55 % | | 488 MB |
| 50 % | 412 MB | 471 MB |
| At rest, heap not filled | 176 MB | 263 MB |

- Outside the heap, the JVM takes about 157 MB without the agent, and 206 to 215 MB with it.
- PostgreSQL took 86 MB of its 256 during the same load.
- Limit of the measure: the application has no feature yet. To measure again at the end of lot 1, and on the NAS one day after the installation.

## Decision 43: checks of a token

Every failure gives 401.

| Claim | Must be | Note |
|---|---|---|
| Signature | Made with a key that the issuer publishes | |
| `iss` | `OIDC_ISSUER`, same text | Personal accounts: `https://login.microsoftonline.com/9188040d-6c67-4c5b-b112-36a304b66dad/v2.0` |
| `aud` | `OIDC_CLIENT_ID` | An access token of version 2.0 holds the client id, not `api://...` |
| `exp` | In the future | |
| `scp` | Contains `access_as_user` | The clients request `api://<client id>/access_as_user` |
| `sub` | In `ADMIN_SUBJECTS` or `USER_SUBJECTS` | Decision 42 |

- `consumers` is a nickname of the personal accounts. It is good for the addresses that a client calls, not for `OIDC_ISSUER`: the tokens hold the
  identifier above, and so does the discovery document of `consumers`.
- `common` is not an issuer: its discovery document gives `https://login.microsoftonline.com/{tenantid}/v2.0`, which no token holds.
- `sub` is different for each registration. With a new registration, the instance recognises none of its users, and their data stays under the
  former `sub`. Keep the first registration.

Sources, read on 2027-01-01: the three discovery documents of Microsoft, and its pages on
[claims](https://learn.microsoft.com/en-us/entra/identity-platform/access-token-claims-reference) and on
[personal accounts](https://learn.microsoft.com/en-us/entra/identity-platform/supported-accounts-validation).

## Assumptions

A1 to A7 were settled on 2026-12-30: see decisions 19 to 23, 29 and 30.

| # | Open assumption | Confirmed by | Needed before |
|---|---|---|---|
| A8 | The access token of a personal account has the issuer, the audience and the scope of decision 43, although the application requests it for itself | The product owner, with a real account and `scripts/check-sign-in.mjs` | The code of step 1.1 |

A new one is added here with a number, the person who confirms it and the step before which it is needed.
