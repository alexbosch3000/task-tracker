# Domain rules

## 1. Tasks and sessions

Work state, always derived, never stored as such:

| State | Condition |
|---|---|
| `running` | One session has no end |
| `paused` | At least one session, none running |
| `planned` | No session, planned start in the future |
| `todo` | No session, no planned start, or it is over |
| `done`, `cancelled` | Closed by the user |

A planned task does not start by itself.

| Command | Effect at time T (`effectiveAt`, else `occurredAt`) |
|---|---|
| Start, T in the past or now | New session from T. `interrupt`: every other running session ends at T, with this task as its cause. `keep`: they go on, with a `parallel-work` warning |
| Start, T in the future | Sets the planned start. No session. The same task started later keeps this planned start |
| Start of a running task | No effect |
| Start of a closed task | The task is open again, and its sessions are kept |
| Pause | The running session ends at T, without a cause |
| Finish, cancel | The last session ends at T if it runs, or if it ended after T. The task is closed at T |
| Reopen | The task is `paused`, or `todo` if it has no session |
| Add a session | Past work. It does not close the task and never cuts another one |
| Create with a past range (`@9h-10h30`) | One session, and the task is `done` at its end. `interrupt`: a running session that covers the range is cut around it. `keep`: it is not |
| Create with a range to come | Sets the planned start and the planned end. No session |
| Create with a range that contains now | A session from the start of the range, still running, and the end of the range as planned end |

Precise cases:

- `interrupt` at a T earlier than the start of the running session: that session is removed, since the user says that the other task ran then.
- A pause shorter than `ignoredPauseSeconds` (60 by default) without a cause is a slip of the finger: the session goes on.
- Two sessions of one task that overlap or touch are merged into one, with a `sessions-merged` warning. The cause of the later one is kept.
- When the start of a task is corrected, and it had interrupted another one at that very moment, the end of the other one moves too.
- A planned end before the planned start: `to-review`, `ends-before-start`.
- End before start, or finish before the start of the last session: outcome `to-review`, reason `ends-before-start`. This is the only refusal on times that can be read.
- Inside a batch, commands are applied by T, then by `sequence`. What is already stored is not replayed.
- Late command, because its device was offline. `interrupt` only touches sessions that began before its `occurredAt`: work started later on another device is never cut or removed. If one of these later starts said `interrupt`, the late session ends at that start.
  Example: phone offline, A starts at 10:00. PC, B starts at 10:30 with `interrupt`. The phone sends A at 11:00. Result: A from 10:00 to 10:30, B still running.

The prototype has no merge, no parallel work, no future time and no late command. Those rules are new. They were approved on 2026-12-30 (decision 23).

## 2. Linked tasks

One field for the user, whatever the origin of the task:

| Field | Local task | Linked task |
|---|---|---|
| Title, description | Typed by the user, editable | From the tool, read-only, even if the tool leaves the description empty |
| Planned start, planned end | Typed by the user, editable | From the tool and read-only if the tool has the date, else typed by the user |
| Key | Typed, editable | From the tool, read-only |
| Link | Pasted, editable | From the tool and read-only if the tool gives one, else pasted by the user |
| Note | Personal, editable | Same. Never sent |
| Work state, sessions, local labels | Belong to the user | Same |
| External status, labels of the tool | none | From the tool, read-only |

- The interface shows a lock and the name of the tool beside each field listed in `external.ownedFields`.
- A value typed for such a field is not lost: it is added to the note, warning `kept-as-note`. With `access: approval` the interface offers a proposal instead (lot 5).
- A local task that becomes linked: its own title and description go to the note if they differ from those of the tool.

### Identification, the same for every tool

| Data | Role | Jira | Planner | To Do | A future tool |
|---|---|---|---|---|---|
| `external_id` | Technical identity. The only one used to match a task. Never shown | issue id | task id | task id | its id |
| `key` | Reference that is shown, typed and searched. Always filled | `ABC-123` | task id | task id | its own key, else its id |
| `url` | Opens the task | yes | if a link was pasted | if a link was pasted | if the tool has one |

- No rule of the domain names a tool. Each connector declares: its identifier and name, whether its keys are readable, which typed texts and links it recognises, and what it can write.
- A key can change (a Jira issue that moves to another project). The next read updates it. The task and its sessions stay the same, since the match uses `external_id`.
- If the keys of a tool are not readable, the interface shows the name of the tool and the link in place of the key.
- Typed or pasted reference: each enabled connector says if it recognises it. The first account, in the order of the configuration, that has the task is linked.
- A key that no tool knows: the task stays local and keeps its key. It is tried again at each full read, and when a tool is added.
- Keys are compared exactly, capitals included: the identifiers of Planner are case-sensitive.
- To add a tool: one connector and its declaration. No migration, no change of the contract, no new version of the clients.

### Life of a linked task

- "Finish" closes the user's work. It never changes the external status.
- A task missing in the tool keeps its sessions.
- A change for the tool is approved or rejected by the user who created the task, and by nobody else.
- A task that leaves a followed source (a query, a list, a plan) is read once by its `external_id` before it can be marked as missing.

## 3. Figures

| Figure | Definition |
|---|---|
| Work time | Sum of the sessions, pauses excluded |
| Elapsed time | First start to closing, or to now, pauses included |
| Interruptions | Sessions minus 1 for a running or closed task, number of sessions for a paused one |
| Total time of a period | Sum over all tasks. Two parallel tasks count twice |
| Real time of a period | Time with at least one running task. Counts once |
| Resolved | Linked task: external status. Local task: `done` |
| Cancelled | Linked task: external status in the configured list. Local task: `cancelled` |

Reference examples (already tested in SQL):

1. A from 9:00 to 9:40, interrupted by B until 10:10, A again until 10:30, then finished. A: work 60 min, elapsed 90 min, 1 interruption. B: work 30 min, 0 interruption.
2. C and D both from 14:00 to 15:00. Total 2 h, real 1 h.

## 4. Planned dates and real dates

| Fact | Planned | Real |
|---|---|---|
| Start | `plannedStart` | Start of the first session |
| End | `plannedEnd`, the due date of the tool | Closing by the user, else closing in the tool |

- Drift = real minus planned. Positive: late. Negative: early. It is computed at each reading, never stored.
- A plan can give a day without a time (`dayOnly`): the drift is then in whole days, and a task closed on the planned day is on time.
- An open task has an end drift only once its planned end is over. A cancelled task has none.
- Starting or finishing a task never changes the plan.
- The drift is measured against the current plan. Each change of plan made here stays in `command`. A change made in the tool replaces the former date.

## 5. Precision and display

Stored: the exact instant, to the millisecond. A typed time (`@9h15`) is stored as 09:15:00.000. Nothing is rounded before the display.

| Shown | Form | Example |
|---|---|---|
| Time today | hour, minute | `09:15` |
| Yesterday, tomorrow | day in words | `hier 14:05` |
| Same year | day, month | `28/12 09:15` |
| Another year | with the year | `28/12/2025 09:15` |
| Day-only plan | without a time | `04/01` |
| Running clock | seconds | `1:42:07` |
| Duration under 1 min, under 1 h, longer | no useless unit | `42 s`, `42 min`, `2 h 05` |
| Drift | sign in words, the largest units only | `30 min de retard`, `1 j d'avance` |
| Detail of a session, export | complete | `28/12/2025 09:15:32`, milliseconds in the export |

A total is computed from exact values and rounded down once. It can differ by one minute from the sum of the rounded lines on the screen.
