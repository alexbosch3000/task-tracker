# Text entry

The client sends the text as typed. Only the backend reads it. The reference time is `occurredAt`, with its offset.

## Parts, in any order

| Part | Form | Meaning |
|---|---|---|
| Label | `#word` | Finds a label without accents or case. A beginning is enough if only one label matches. Else a new label is created |
| Key | `ABC-123`, or a form declared by a connector | For `ABC-123`: 2 or more capitals or digits, the first one a capital, a hyphen, a number. Only as the first word of the title, or in an address |
| Address | `https://...` | Kept as the link. Each connector reads the key in the links of its own tool. Before lot 2: only `/browse/ABC-123` |
| Start | `@9h15`, `@9:15`, `@9h` | Today at that time |
| Range | `@9h-10h30` | Past: a session that is over. To come: planned start and planned end. Now inside it: started, with a planned end |
| Day | `@hier 14h`, `@demain 9h`, `@28/12 9h15-10h` | Before the time |
| Ago | `@-20` | 20 minutes ago |
| End | `fin 10h30` | Only when a task is edited |
| Title | the rest | |

A time alone (`9h15-10h`) needs no `@` when a task is edited.

## Rules

- Without a title: the key, else the label with a number if it is already used today ("Réunion 2"), else the host of the address.
- `JJ/MM` without a year: the nearest date in time, past or future, within 6 months.
- A time today that is still to come plans the task.
- A typed time has no seconds: `@9h15` is 09:15:00.000. A start by button keeps the exact instant.
- `end` before `start` on a range: `to-review`, `ends-before-start`. A range is never read as going over midnight.
- An impossible time (`@25h`, `@45/12 9h`): `to-review`, `unreadable-date`. The text is kept.
- The same key, or the same title without a key, as a task that is open or was closed today: that task goes on, no new one is made. Not if a time is typed.

## Cases

Reference time: Wednesday 2026-12-30, 09:00, Europe/Paris. Existing labels: Réunion, Cérémonie, Réalisation, Pilotage, Acculturation, Communication.

| Text | Title | Key | Labels | Time |
|---|---|---|---|---|
| `ABC-123 Préparer la démo #pilotage` | Préparer la démo | ABC-123 | Pilotage | |
| `Daily #ceremonie @8h-8h30` | Daily | | Cérémonie | 30 Dec 08:00 to 08:30 |
| `Incident @8h45` | Incident | | | starts 30 Dec 08:45 |
| `Incident @-20` | Incident | | | starts 30 Dec 08:40 |
| `Veille @hier 14h-15h30` | Veille | | | 29 Dec 14:00 to 15:30 |
| `Atelier @28/12 9h15-10h` | Atelier | | | 28 Dec 09:15 to 10:00 |
| `Atelier @04/01 9h` | Atelier | | | planned 4 Jan 2027 09:00 |
| `Revue @14h` | Revue | | | planned 30 Dec 14:00 |
| `Atelier @14h-15h30` | Atelier | | | planned 30 Dec 14:00 to 15:30 |
| `Astreinte @8h30-10h` | Astreinte | | | running since 08:30, planned end 10:00 |
| `#reu` | Réunion | | Réunion | |
| `Budget #finops` | Budget | | finops (created) | |
| `Point #re` | Point | | re (created) | |
| `ABC-7` | ABC-7 | ABC-7 | | |
| `https://acme.example/browse/XY-9` | XY-9 | XY-9 | | |
| `1234` | 1234 | | | |
| `Migrer vers SHA-256` | Migrer vers SHA-256 | | | |
| `X @10h-9h` | X | | | to review: ends-before-start |
| `X @25h` | X | | | to review: unreadable-date |

Edit of a task that runs since 09:00, at 12:00:

| Text | Effect |
|---|---|
| `fin 11h30` | Finished at 11:30 |
| `9h15` | Started at 09:15 |
| `@9h15-10h` | One session from 09:15 to 10:00, finished |
| `Nouveau titre #reunion` | New title, label added |

## Differences from the prototype

| Case | Prototype | Here |
|---|---|---|
| Future time | Refused | Plans the task |
| Day and month still to come this year | Last year | Nearest date |
| Beginning of a label that fits several | Refused | New label |
| Name of a new label | First letter made a capital | As typed (`FinOps`) |
| Key in the middle of a title (`SHA-256`) | Read as a key, removed from the title | Left in the title |
