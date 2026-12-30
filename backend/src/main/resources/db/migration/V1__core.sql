-- Lot 1: tasks, work sessions, labels, commands.
-- Principles
--   * Every durable fact is a row. Nothing is derived and stored: state and KPIs come from views.
--   * Identifiers of tasks, sessions and commands are created by the client, so that offline entry works.
--   * All instants are timestamptz, kept to the millisecond and never rounded. The user's time zone is only
--     used to cut days, in reports and in plans. Shortening a time is the work of the display.
--   * Planned dates and real dates are separate facts. A correction of one never changes the other.
-- Requires PostgreSQL 14 or later (multiranges).

CREATE EXTENSION IF NOT EXISTS btree_gist;

CREATE TABLE app_user (
    id           uuid        PRIMARY KEY,
    oidc_subject text        NOT NULL UNIQUE,          -- "sub" claim of the identity provider
    display_name text        NOT NULL,
    time_zone    text        NOT NULL DEFAULT 'Europe/Paris',
    created_at   timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE device (
    id           uuid        PRIMARY KEY,
    user_id      uuid        NOT NULL REFERENCES app_user,
    name         text        NOT NULL,
    kind         text        NOT NULL CHECK (kind IN ('pwa', 'android-widget', 'windows-widget', 'claude-widget')),
    last_seen_at timestamptz,
    revoked_at   timestamptz,                          -- lost device: every later command is refused
    created_at   timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE task (
    id               uuid        PRIMARY KEY,          -- created by the client
    user_id          uuid        NOT NULL REFERENCES app_user,
    title            text        NOT NULL CHECK (btrim(title) <> ''),
    description      text,                             -- plain text
    -- Reference in an external tool, as typed or read in a pasted link. The same two fields for every tool.
    key              text CHECK (key <> ''),
    url              text,
    note             text,                             -- always local, never sent to an external tool
    status           text        NOT NULL DEFAULT 'open' CHECK (status IN ('open', 'done', 'cancelled')),
    -- The plan. "day only": the user gave a day without a time, stored as the start of that day.
    planned_start_at       timestamptz,                -- a date to come makes the task "planned"
    planned_start_day_only boolean NOT NULL DEFAULT false,
    planned_end_at         timestamptz,
    planned_end_day_only   boolean NOT NULL DEFAULT false,
    closed_at        timestamptz,
    version          integer     NOT NULL DEFAULT 0,   -- optimistic lock
    created_at       timestamptz NOT NULL DEFAULT now(),
    CHECK ((status = 'open') = (closed_at IS NULL))
);
CREATE INDEX task_open_idx   ON task (user_id) WHERE status = 'open';
CREATE INDEX task_key_idx    ON task (user_id, key) WHERE key IS NOT NULL;
CREATE INDEX task_closed_idx ON task (user_id, closed_at) WHERE status <> 'open';

CREATE TABLE work_session (
    id                     uuid        PRIMARY KEY,
    task_id                uuid        NOT NULL REFERENCES task,
    started_at             timestamptz NOT NULL,
    ended_at               timestamptz,                -- NULL: running now
    interrupted_by_task_id uuid        REFERENCES task, -- NULL: plain pause or end of the task
    CHECK (ended_at >= started_at),
    CHECK (interrupted_by_task_id IS NULL OR (ended_at IS NOT NULL AND interrupted_by_task_id <> task_id)),
    -- Two sessions of ONE task never overlap, so a task has one running session at most, even with
    -- two backend instances. Sessions of DIFFERENT tasks may overlap: parallel work is allowed.
    CONSTRAINT work_session_no_overlap
        EXCLUDE USING gist (task_id WITH =, tstzrange(started_at, ended_at) WITH &&)
);
CREATE INDEX work_session_time_idx ON work_session (started_at, ended_at);

CREATE TABLE label (
    id              uuid PRIMARY KEY,
    user_id         uuid NOT NULL REFERENCES app_user,
    name            text NOT NULL,
    normalized_name text NOT NULL,                     -- lower case, no accent: "Réunion" and "reunion" are one label
    UNIQUE (user_id, normalized_name)
);

CREATE TABLE task_label (
    task_id  uuid NOT NULL REFERENCES task,
    label_id uuid NOT NULL REFERENCES label,
    PRIMARY KEY (task_id, label_id)
);
CREATE INDEX task_label_label_idx ON task_label (label_id);

-- Append-only. Three uses: drop duplicates (primary key), audit trail, "to review" list.
CREATE TABLE command (
    id             uuid        PRIMARY KEY,            -- created by the client
    user_id        uuid        NOT NULL REFERENCES app_user,
    device_id      uuid        NOT NULL REFERENCES device,
    sequence       bigint      NOT NULL,               -- order on that device
    type           text        NOT NULL,
    task_id        uuid,                               -- no foreign key: a rejected command may name an unknown task
    payload        jsonb       NOT NULL DEFAULT '{}',
    occurred_at    timestamptz NOT NULL,               -- time of the tap, on the device's clock
    received_at    timestamptz NOT NULL DEFAULT now(),
    outcome        text        NOT NULL CHECK (outcome IN ('applied', 'to-review')),
    outcome_detail text,                               -- reason code, for example ends-before-start
    dismissed_at   timestamptz,                        -- the user has dealt with a command to review
    UNIQUE (device_id, sequence)
);
CREATE INDEX command_task_idx   ON command (task_id, occurred_at);
CREATE INDEX command_review_idx ON command (user_id) WHERE outcome = 'to-review' AND dismissed_at IS NULL;

-- Technical data, managed by the admin API only.
-- One JSON document describes the whole instance. It is kept in Git and applied as a whole.
CREATE TABLE instance_config (
    only_row   boolean     PRIMARY KEY DEFAULT true CHECK (only_row),
    version    integer     NOT NULL DEFAULT 1,         -- becomes the ETag
    document   jsonb       NOT NULL,                   -- never holds a secret
    updated_at timestamptz NOT NULL DEFAULT now(),
    updated_by text        NOT NULL                    -- OIDC subject
);

CREATE TABLE instance_secret (
    name       text        PRIMARY KEY,                -- for example todo.client-secret
    ciphertext bytea       NOT NULL,                   -- encrypted with the master key, which stays outside the database
    key_id     text        NOT NULL,
    updated_at timestamptz NOT NULL DEFAULT now()
);

-- Append-only. Who changed what in the technical data. Never holds a secret.
CREATE TABLE admin_event (
    id          bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    occurred_at timestamptz NOT NULL DEFAULT now(),
    actor       text        NOT NULL,                  -- OIDC subject
    action      text        NOT NULL,                  -- operationId of the admin API
    target      text,
    detail      jsonb       NOT NULL DEFAULT '{}'
);
CREATE INDEX admin_event_time_idx ON admin_event (occurred_at);

-- Drift: real date minus planned date. Positive: late. In whole days if the plan gives a day only.
CREATE FUNCTION start_drift(p_planned timestamptz, p_real timestamptz, p_day_only boolean, p_zone text)
RETURNS interval LANGUAGE sql STABLE AS $$
    SELECT CASE WHEN p_day_only THEN make_interval(days => (p_real AT TIME ZONE p_zone)::date - (p_planned AT TIME ZONE p_zone)::date)
                ELSE p_real - p_planned END;
$$;
-- An open task has an end drift only once its planned end is over: it then grows until the task is closed.
CREATE FUNCTION end_drift(p_planned timestamptz, p_closed timestamptz, p_day_only boolean, p_zone text)
RETURNS interval LANGUAGE sql STABLE AS $$
    SELECT CASE WHEN p_closed IS NOT NULL OR d > interval '0' THEN d END
    FROM (SELECT start_drift(p_planned, coalesce(p_closed, now()), p_day_only, p_zone) AS d) x;
$$;

-- Derived state and figures of each task. Views only: a corrected session corrects every KPI at once.
CREATE VIEW task_metrics AS
SELECT t.id AS task_id,
       CASE WHEN t.status <> 'open'          THEN t.status
            WHEN s.running                   THEN 'running'
            WHEN s.sessions > 0              THEN 'paused'
            WHEN t.planned_start_at > now()  THEN 'planned'
            ELSE 'todo' END                                         AS state,
       s.first_start,
       coalesce(s.work, interval '0')                               AS work_time,     -- pauses excluded
       coalesce(coalesce(t.closed_at, now()) - s.first_start, interval '0') AS elapsed_time, -- pauses included
       greatest(s.sessions - CASE WHEN t.status = 'open' AND NOT s.running THEN 0 ELSE 1 END, 0) AS interruptions,
       start_drift(t.planned_start_at, s.first_start, t.planned_start_day_only, u.time_zone) AS start_drift,
       CASE WHEN t.status <> 'cancelled' THEN end_drift(t.planned_end_at, t.closed_at, t.planned_end_day_only, u.time_zone) END AS end_drift
FROM task t
JOIN app_user u ON u.id = t.user_id
CROSS JOIN LATERAL (
    SELECT count(*)::int                                            AS sessions,
           coalesce(bool_or(w.ended_at IS NULL), false)             AS running,
           min(w.started_at)                                        AS first_start,
           sum(coalesce(w.ended_at, now()) - w.started_at)          AS work
    FROM work_session w WHERE w.task_id = t.id
) s;

-- Time over a period, optionally for one label.
--   total_time: sum of the sessions. Two parallel tasks count twice.
--   real_time : time during which at least one task ran. Parallel tasks count once.
CREATE FUNCTION time_spent(p_user uuid, p_from timestamptz, p_to timestamptz, p_label uuid DEFAULT NULL)
RETURNS TABLE (total_time interval, real_time interval)
LANGUAGE sql STABLE AS $$
    WITH part AS (
        -- greatest(): a device clock slightly ahead must not make an invalid range
        SELECT tstzrange(w.started_at, greatest(coalesce(w.ended_at, now()), w.started_at)) * tstzrange(p_from, p_to) AS r
        FROM work_session w JOIN task t ON t.id = w.task_id
        WHERE t.user_id = p_user
          AND w.started_at < p_to AND coalesce(w.ended_at, 'infinity') > p_from
          AND (p_label IS NULL OR EXISTS (SELECT 1 FROM task_label l WHERE l.task_id = t.id AND l.label_id = p_label))
    )
    SELECT coalesce((SELECT sum(upper(r) - lower(r)) FROM part), interval '0'),
           coalesce((SELECT sum(upper(u) - lower(u)) FROM unnest((SELECT range_agg(r) FROM part)) AS u), interval '0');
$$;
