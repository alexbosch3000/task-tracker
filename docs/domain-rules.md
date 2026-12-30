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
| Start, T in the future | Sets the planned start. No session |
| Start of a running task | No effect |
| Start of a closed task | The task is open again, and its sessions are kept |
| Pause | The running session ends at T, without a cause |
| Finish, cancel | The last session ends at T if it runs, or if it ended after T. The task is closed at T |
| Reopen | The task is `paused`, or `todo` if it has no session |
| Add a session | Past work. It does not close the task and never cuts another one |
| Create with a range (`@9h-10h30`) | One session, and the task is `done` at its end. `interrupt`: a running session that covers the range is cut around it. `keep`: it is not |

Precise cases:

- `interrupt` at a T earlier than the start of the running session: that session is removed, since the user says that the other task ran then.
- A pause shorter than `ignoredPauseSeconds` (60 by default) without a cause is a slip of the finger: the session goes on.
- Two sessions of one task that overlap or touch are merged into one, with a `sessions-merged` warning. The cause of the later one is kept.
- When the start of a task is corrected, and it had interrupted another one at that very moment, the end of the other one moves too.
- End before start, or finish before the start of the last session: outcome `to-review`, reason `ends-before-start`. This is the only refusal on times that can be read.
- Inside a batch, commands are applied by T, then by `sequence`. What is already stored is not replayed.
- Late command, because its device was offline. `interrupt` only touches sessions that began before its `occurredAt`: work started later on another device is never cut or removed. If one of these later starts said `interrupt`, the late session ends at that start.
  Example: phone offline, A starts at 10:00. PC, B starts at 10:30 with `interrupt`. The phone sends A at 11:00. Result: A from 10:00 to 10:30, B still running.

The prototype has no merge, no parallel work, no future time and no late command. Those rules are new and need your approval (assumption A4).

## 2. Linked tasks

- "Finish" closes the user's work. It never changes the external status.
- Title typed on a linked task: kept as the local note, warning `title-kept-as-note`.
- A task missing in the tool keeps its sessions.
- A change for the tool is approved or rejected by the user who created the task, and by nobody else.
- An issue that leaves the followed Jira query is read once by its key before it can be marked as missing.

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
