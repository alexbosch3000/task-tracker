# Backlog

Ideas that are not in the plan. One line each, with the reason. Nothing here is decided.

- Unlock step 5.5 earlier with a CSV export of the time per Jira key, if approvals take too long.
- Image for `linux/arm64`, if an instance ever runs on such a host.
- Webhooks in place of polling, once the instance has a public address.
- History of the changes of plan, to compare the real date with the first plan and not only with the current one.
- Estimated work time beside the work done. Jira has an original estimate.
- Report on drifts: share of the tasks closed late, average delay by label.
- Start date of Jira issues, read from a custom field named in the configuration.
- Reminder in the evening when a task still runs.
- Import of the history of the Claude widget, if step 6.2 is delayed.
- One invalid command makes `POST /commands` answer 400 for the whole batch: no command gets an outcome, and the queue of the device stays blocked. To decide before step 1.4.
- The return address of OAuth needs the public address of the instance, which no setting gives and which is not read from headers (decision 33). To solve before step 2.2.
- `MASTER_KEY` is 64 hexadecimal characters when `deploy/nas/prepare.sh` creates it, but the application accepts any text. To check at the start, from step 1.7.
- The OpenTelemetry agent exports the query text of each request (`url.query`, seen with version 2.34.0). `GET /tasks?q=` will put titles in the traces, against rule 6 of `CLAUDE.md`. To solve before step 1.5.
- Three settings of `backend/docker-entrypoint.sh`, `OTEL_INSTRUMENTATION_COMMON_LOGGING_*`, are deprecated: the agent 2.34.0 says that its version 3.0 removes them. To change before that update, or the logs lose their trace id.
- A NAS that is off sends no email. A check from outside, for example by the router or by a phone, would see it.
- After a restore, the commands sent since the dump are lost: the devices have removed them from their queue. A device could keep them for two days and send them again, since a duplicate has no effect.
