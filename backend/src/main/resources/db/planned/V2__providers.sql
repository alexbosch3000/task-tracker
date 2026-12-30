-- Lot 2: read-only link to external tools (To Do first, then Jira and Planner).
-- A task without a row in external_task is a local task. There is no "local" provider row.
-- Which providers are enabled, and their access mode, is in instance_config.
-- The list of tools is open: it lives in the code, one connector per tool. A new tool needs no migration.

CREATE TABLE provider_account (
    id             uuid        PRIMARY KEY,
    user_id        uuid        NOT NULL REFERENCES app_user,
    provider       text        NOT NULL CHECK (provider ~ '^[a-z][a-z0-9-]*$'), -- todo, planner, jira...
    account_name   text        NOT NULL,               -- shown to the user
    base_url       text,                               -- for a tool with one address per site
    UNIQUE (user_id, provider, account_name)
);

-- What is followed in an account: a To Do list, a Planner plan, a Jira query. Each one advances on its own.
CREATE TABLE sync_source (
    id                  uuid        PRIMARY KEY,
    provider_account_id uuid        NOT NULL REFERENCES provider_account ON DELETE CASCADE,
    external_ref        text        NOT NULL,          -- list id, plan id or JQL
    name                text        NOT NULL,
    cursor              text,                          -- last update seen, for tools read incrementally (Jira)
    last_success_at     timestamptz,                   -- shown to the user: "Jira: 3 min ago"
    last_full_read_at   timestamptz,
    next_run_at         timestamptz NOT NULL DEFAULT now(),
    paused              boolean     NOT NULL DEFAULT false, -- set by the admin API
    failures            integer     NOT NULL DEFAULT 0, -- consecutive, drives the back-off
    last_error          text,
    UNIQUE (provider_account_id, external_ref)
);
CREATE INDEX sync_source_due_idx ON sync_source (next_run_at) WHERE NOT paused;

-- Kept apart, so that the reporting role can be denied this table alone.
CREATE TABLE provider_token (
    provider_account_id uuid        PRIMARY KEY REFERENCES provider_account ON DELETE CASCADE,
    ciphertext          bytea       NOT NULL,          -- encrypted by the backend, the key is never in the database
    key_id              text        NOT NULL,          -- allows key rotation
    expires_at          timestamptz NOT NULL,
    updated_at          timestamptz NOT NULL DEFAULT now()
);

-- A copy of what the external tool says. Only the synchronisation writes here, never a user command.
CREATE TABLE external_task (
    task_id             uuid        PRIMARY KEY REFERENCES task, -- at most one external tool per task
    provider_account_id uuid        NOT NULL REFERENCES provider_account,
    sync_source_id      uuid        REFERENCES sync_source ON DELETE SET NULL, -- NULL: read alone, from a typed key
    external_id         text        NOT NULL,          -- technical identity: never changes, the only one used to match
    external_key        text        NOT NULL CHECK (external_key <> ''), -- the tool's own key (ABC-123), else external_id. Can change
    url                 text,
    title               text        NOT NULL,
    status              text        NOT NULL,          -- as the tool names it
    status_group        text        NOT NULL CHECK (status_group IN ('open', 'done', 'cancelled')),
    description         text,                          -- converted to plain text
    start_at            timestamptz,                   -- the tools plan by day: start of that day in the user's time zone
    due_at              timestamptz,                   -- same
    closed_at           timestamptz,
    labels              text[]      NOT NULL DEFAULT '{}',
    external_version    text,                          -- etag or update time, to detect a change
    missing_since       timestamptz,                   -- deleted or out of reach in the tool: sessions are kept
    synced_at           timestamptz NOT NULL DEFAULT now(),
    UNIQUE (provider_account_id, external_id)
);

CREATE INDEX external_task_source_idx ON external_task (sync_source_id);
CREATE INDEX external_task_key_idx    ON external_task (provider_account_id, external_key);

-- A task with a key and no row in external_task waits for a tool that knows this key. Entry never waits.

-- A task created offline can turn out to be a task that already exists. Its later commands still name
-- the identifier made on the device: this table leads them to the right task.
CREATE TABLE task_alias (
    alias_id uuid PRIMARY KEY,
    task_id  uuid NOT NULL REFERENCES task,
    CHECK (alias_id <> task_id)
);

-- What the clients read: one field for a key, a title, a description or a planned date, whatever its origin.
-- The tool owns the key, the title and the description of a linked task, and the link and a planned date only if it has one.
CREATE VIEW task_overview AS
SELECT t.id, t.user_id,
       coalesce(e.title, t.title)                              AS title,
       CASE WHEN e.task_id IS NULL THEN t.description ELSE e.description END AS description,
       coalesce(e.external_key, t.key)                         AS key,
       coalesce(e.url, t.url)                                  AS url,
       a.provider, e.status                                    AS external_status,
       CASE WHEN m.state NOT IN ('planned', 'todo') THEN m.state
            WHEN p.start_at > now() THEN 'planned' ELSE 'todo' END AS work_state,
       coalesce(e.status_group, t.status)                      AS resolution,  -- used by "resolved" and "cancelled" KPIs
       CASE WHEN e.task_id IS NULL THEN t.closed_at ELSE e.closed_at END AS resolved_at,
       p.start_at AS planned_start_at, p.start_day_only AS planned_start_day_only,
       p.end_at   AS planned_end_at,   p.end_day_only   AS planned_end_day_only,
       m.first_start, t.closed_at, t.note,
       e.task_id IS NOT NULL                                   AS linked,
       e.missing_since IS NOT NULL                             AS missing,
       m.work_time, m.elapsed_time, m.interruptions,
       start_drift(p.start_at, m.first_start, p.start_day_only, u.time_zone) AS start_drift,
       CASE WHEN t.status <> 'cancelled' THEN end_drift(p.end_at, coalesce(t.closed_at, e.closed_at), p.end_day_only, u.time_zone) END AS end_drift
FROM task t
JOIN app_user u ON u.id = t.user_id
JOIN task_metrics m ON m.task_id = t.id
LEFT JOIN external_task e ON e.task_id = t.id
LEFT JOIN provider_account a ON a.id = e.provider_account_id
CROSS JOIN LATERAL (
    SELECT coalesce(e.start_at, t.planned_start_at) AS start_at, e.start_at IS NOT NULL OR t.planned_start_day_only AS start_day_only,
           coalesce(e.due_at, t.planned_end_at)     AS end_at,   e.due_at IS NOT NULL OR t.planned_end_day_only     AS end_day_only
) p;

-- One scheduled job at a time across all backend instances (ShedLock, standard structure).
CREATE TABLE shedlock (
    name       varchar(64)  PRIMARY KEY,
    lock_until timestamp    NOT NULL,
    locked_at  timestamp    NOT NULL,
    locked_by  varchar(255) NOT NULL
);
