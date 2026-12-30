-- Plays the agreed rules against the model. Any failed ASSERT stops the script.
\set ON_ERROR_STOP on
SET TIME ZONE 'Europe/Paris';

CREATE FUNCTION uid(n int) RETURNS uuid LANGUAGE sql IMMUTABLE AS $$ SELECT ('00000000-0000-0000-0000-' || lpad(n::text, 12, '0'))::uuid $$;
CREATE FUNCTION refused(q text, expected text) RETURNS void LANGUAGE plpgsql AS $$
BEGIN
    EXECUTE q;
    RAISE EXCEPTION 'was accepted: %', q;
EXCEPTION WHEN OTHERS THEN
    IF SQLSTATE <> expected THEN RAISE; END IF;
END $$;

INSERT INTO app_user (id, oidc_subject, display_name) VALUES (uid(1), 'sub-1', 'Test');
INSERT INTO device (id, user_id, name, kind) VALUES (uid(2), uid(1), 'phone', 'android-widget');
INSERT INTO label (id, user_id, name, normalized_name) VALUES (uid(3), uid(1), 'Pilotage', 'pilotage'), (uid(4), uid(1), 'Réunion', 'reunion');

-- 1. A runs 9:00-9:40, B interrupts it until 10:10, A goes on until 10:30
INSERT INTO task (id, user_id, title, status, closed_at) VALUES
    (uid(10), uid(1), 'A', 'done', '2026-12-29 10:30'), (uid(11), uid(1), 'B', 'done', '2026-12-29 10:10');
INSERT INTO work_session VALUES
    (uid(20), uid(10), '2026-12-29 09:00', '2026-12-29 09:40', uid(11)),
    (uid(21), uid(11), '2026-12-29 09:40', '2026-12-29 10:10', NULL),
    (uid(22), uid(10), '2026-12-29 10:10', '2026-12-29 10:30', NULL);
INSERT INTO task_label VALUES (uid(10), uid(3));
DO $$ DECLARE m task_metrics; BEGIN
    SELECT * INTO m FROM task_metrics WHERE task_id = uid(10);
    ASSERT m.state = 'done' AND m.work_time = '60 min' AND m.elapsed_time = '90 min' AND m.interruptions = 1, m::text;
    SELECT * INTO m FROM task_metrics WHERE task_id = uid(11);
    ASSERT m.work_time = '30 min' AND m.interruptions = 0, m::text;
END $$;

-- 2. Two parallel tasks from 14:00 to 15:00: 2 h in total, 1 h of real time. Label filter
INSERT INTO task (id, user_id, title) VALUES (uid(12), uid(1), 'C'), (uid(13), uid(1), 'D');
INSERT INTO work_session VALUES
    (uid(23), uid(12), '2026-12-29 14:00', '2026-12-29 15:00', NULL), (uid(24), uid(13), '2026-12-29 14:00', '2026-12-29 15:00', NULL);
DO $$ DECLARE r record; BEGIN
    SELECT * INTO r FROM time_spent(uid(1), '2026-12-29 14:00', '2026-12-29 15:00');
    ASSERT r.total_time = '2 h' AND r.real_time = '1 h', r::text;
    SELECT * INTO r FROM time_spent(uid(1), '2026-12-29 00:00', '2026-12-30 00:00', uid(3));
    ASSERT r.total_time = '60 min' AND r.real_time = '60 min', r::text;
    SELECT * INTO r FROM time_spent(uid(1), '2026-12-29 09:30', '2026-12-29 09:50');  -- cut at both ends
    ASSERT r.total_time = '20 min', r::text;
    ASSERT (SELECT state = 'paused' AND interruptions = 1 FROM task_metrics WHERE task_id = uid(12));
    SELECT * INTO r FROM time_spent(uid(1), '2020-01-01', '2020-01-02');
    ASSERT r.total_time = '0' AND r.real_time = '0', r::text;
END $$;

-- 3. States: todo, planned, running. A device clock ahead does not break the report
INSERT INTO task (id, user_id, title, planned_start_at) VALUES (uid(14), uid(1), 'E', now() + interval '1 day'), (uid(15), uid(1), 'F', NULL), (uid(16), uid(1), 'G', NULL);
INSERT INTO work_session VALUES (uid(25), uid(16), now() + interval '30 s', NULL, NULL);
DO $$ BEGIN
    ASSERT (SELECT string_agg(state, ',' ORDER BY task_id) FROM task_metrics WHERE task_id IN (uid(14), uid(15), uid(16))) = 'planned,todo,running';
    PERFORM * FROM time_spent(uid(1), now() - interval '1 day', now() + interval '1 day');
END $$;

-- 4. What the database refuses
SELECT refused($q$ INSERT INTO work_session VALUES (uid(30), uid(15), '2026-12-29 10:00', '2026-12-29 09:00', NULL) $q$, '23514');  -- ends before it starts
SELECT refused($q$ INSERT INTO work_session VALUES (uid(31), uid(16), now() + interval '1 min', NULL, NULL) $q$, '23P01');               -- same task running twice
SELECT refused($q$ INSERT INTO label VALUES (uid(5), uid(1), 'reunion', 'reunion') $q$, '23505');                                        -- same label
SELECT refused($q$ UPDATE task SET status = 'done' WHERE id = uid(15) $q$, '23514');                                                     -- closed without a date

-- 5. The same command twice is applied once
INSERT INTO command (id, user_id, device_id, sequence, type, occurred_at, outcome) VALUES (uid(40), uid(1), uid(2), 1, 'start-task', now(), 'applied');
WITH again AS (INSERT INTO command (id, user_id, device_id, sequence, type, occurred_at, outcome) VALUES (uid(40), uid(1), uid(2), 1, 'start-task', now(), 'applied') ON CONFLICT (id) DO NOTHING RETURNING 1)
SELECT count(*) AS duplicates_applied FROM again;

-- 6. A local task gets linked: the external tool prevails, the sessions stay
INSERT INTO provider_account (id, user_id, provider, account_name) VALUES (uid(50), uid(1), 'jira', 'demo');
INSERT INTO external_task (task_id, provider_account_id, external_id, external_key, title, status, status_group) VALUES (uid(10), uid(50), '10010', 'ABC-123', 'Titre Jira', 'In Progress', 'open');
DO $$ DECLARE v task_overview; BEGIN
    SELECT * INTO v FROM task_overview WHERE id = uid(10);
    ASSERT v.title = 'Titre Jira' AND v.work_state = 'done' AND v.resolution = 'open' AND v.resolved_at IS NULL AND v.work_time = '60 min', v::text;
    SELECT * INTO v FROM task_overview WHERE id = uid(11);
    ASSERT v.title = 'B' AND NOT v.linked AND v.resolution = 'done', v::text;
END $$;

-- 7. One synchronisation cycle, with the statements that the backend will run
INSERT INTO sync_source (id, provider_account_id, external_ref, name) VALUES (uid(51), uid(50), 'assignee = currentUser()', 'Mine'), (uid(52), uid(50), 'project = X', 'Other');
INSERT INTO task (id, user_id, title) VALUES (uid(70), uid(1), 'x'), (uid(71), uid(1), 'x'), (uid(72), uid(1), 'x');
INSERT INTO external_task (task_id, provider_account_id, sync_source_id, external_id, external_key, title, status, status_group, external_version, synced_at) VALUES
    (uid(70), uid(50), uid(51), 'e1', 'e1', 'Same',    'Open', 'open', 'v1', now() - interval '1 h'),
    (uid(71), uid(50), uid(51), 'e2', 'e2', 'Deleted', 'Open', 'open', 'v1', now() - interval '1 h'),
    (uid(72), uid(50), uid(52), 'e3', 'e3', 'Other source', 'Open', 'open', 'v1', now() - interval '1 h');
CREATE FUNCTION seen(p_id text, p_title text, p_version text) RETURNS void LANGUAGE sql AS $$
    UPDATE external_task SET title = p_title, external_version = p_version, missing_since = NULL, synced_at = now()
    WHERE provider_account_id = uid(50) AND external_id = p_id $$;
CREATE FUNCTION close_full_read(p_source uuid, p_started timestamptz) RETURNS void LANGUAGE sql AS $$
    UPDATE external_task SET missing_since = now() WHERE sync_source_id = p_source AND synced_at < p_started AND missing_since IS NULL $$;
SELECT seen('e1', 'Renamed', 'v2'); SELECT close_full_read(uid(51), now() - interval '1 min');
DO $$ BEGIN
    ASSERT (SELECT title = 'Renamed' AND missing_since IS NULL FROM external_task WHERE external_id = 'e1');
    ASSERT (SELECT missing_since IS NOT NULL FROM external_task WHERE external_id = 'e2'), 'absent from a full read';
    ASSERT (SELECT missing_since IS NULL FROM external_task WHERE external_id = 'e3'), 'another source is untouched';
END $$;
SELECT seen('e2', 'Back', 'v3');
DO $$ BEGIN ASSERT (SELECT missing_since IS NULL FROM external_task WHERE external_id = 'e2'), 'found again'; END $$;

-- 8. ABC-9 was typed offline as task 80 and exists already as task 70: sessions move, the alias leads later commands
INSERT INTO task (id, user_id, title, key) VALUES (uid(80), uid(1), 'ABC-9', 'ABC-9');
INSERT INTO work_session VALUES (uid(81), uid(80), '2026-12-29 16:00', '2026-12-29 16:20', NULL);
BEGIN;
UPDATE work_session SET task_id = uid(70) WHERE task_id = uid(80);
INSERT INTO task_alias VALUES (uid(80), uid(70));
UPDATE command SET task_id = uid(70) WHERE task_id = uid(80);
DELETE FROM task_label WHERE task_id = uid(80);
DELETE FROM task WHERE id = uid(80);
COMMIT;
DO $$ BEGIN
    ASSERT (SELECT work_time = '20 min' FROM task_overview WHERE id = uid(70));
    ASSERT (SELECT task_id = uid(70) FROM task_alias WHERE alias_id = uid(80));
END $$;

-- 9. Nothing leaves without an approval
SELECT refused($q$ INSERT INTO outbound_change (id, task_id, provider_account_id, kind, new_value, state) VALUES (uid(60), uid(10), uid(50), 'log-time', '{}', 'approved') $q$, '23514');
INSERT INTO outbound_change (id, task_id, provider_account_id, kind, new_value, state, decided_by, decided_at) VALUES (uid(61), uid(10), uid(50), 'log-time', '{"seconds": 3600}', 'approved', uid(1), now());

-- 10. One configuration per instance
INSERT INTO instance_config (document, updated_by) VALUES ('{"name": "personal"}', 'sub-1');
SELECT refused($q$ INSERT INTO instance_config (document, updated_by) VALUES ('{}', 'sub-1') $q$, '23505');
SELECT refused($q$ INSERT INTO instance_config (only_row, document, updated_by) VALUES (false, '{}', 'sub-1') $q$, '23514');

-- 11. Times are kept to the millisecond
INSERT INTO task (id, user_id, title) VALUES (uid(90), uid(1), 'H');
INSERT INTO work_session VALUES (uid(91), uid(90), '2026-12-29 17:00:00.123', '2026-12-29 17:00:01.456', NULL);
DO $$ BEGIN
    ASSERT (SELECT to_char(started_at, 'HH24:MI:SS.MS') = '17:00:00.123' FROM work_session WHERE id = uid(91));
    ASSERT (SELECT work_time = '1.333 s' FROM task_metrics WHERE task_id = uid(90));
END $$;

-- 12. Planned dates against real dates
INSERT INTO task (id, user_id, title, status, closed_at, planned_start_at, planned_start_day_only, planned_end_at, planned_end_day_only) VALUES
    (uid(100), uid(1), 'By time',      'done',      '2026-12-29 11:30', '2026-12-29 09:00', false, '2026-12-29 11:00', false),
    (uid(101), uid(1), 'By day',       'done',      '2026-12-29 23:30', '2026-12-28 00:00', true,  '2026-12-29 00:00', true),
    (uid(102), uid(1), 'Overdue',      'open',      NULL,               NULL,               false, now() - interval '2 h', false),
    (uid(103), uid(1), 'Not due',      'open',      NULL,               NULL,               false, now() + interval '2 h', false),
    (uid(104), uid(1), 'Cancelled',    'cancelled', '2026-12-29 12:00', NULL,               false, '2026-12-29 11:00', false),
    (uid(105), uid(1), 'Clock change', 'done',      '2026-03-30 10:00', NULL,               false, '2026-03-28 00:00', true);
INSERT INTO work_session VALUES (uid(110), uid(100), '2026-12-29 08:45', '2026-12-29 11:30', NULL), (uid(111), uid(101), '2026-12-29 08:00', '2026-12-29 09:00', NULL);
DO $$ DECLARE v task_overview; BEGIN
    ASSERT (SELECT start_drift = '-15 min' AND end_drift = '30 min' FROM task_metrics WHERE task_id = uid(100)), 'early start, late end';
    ASSERT (SELECT start_drift = '1 day' AND end_drift = '0' FROM task_metrics WHERE task_id = uid(101)), 'closed on the planned day is on time';
    ASSERT (SELECT start_drift IS NULL AND end_drift BETWEEN '2 h' AND '2 h 1 min' FROM task_metrics WHERE task_id = uid(102)), 'open and overdue';
    ASSERT (SELECT end_drift IS NULL FROM task_metrics WHERE task_id = uid(103)), 'open and not due';
    ASSERT (SELECT end_drift IS NULL FROM task_metrics WHERE task_id = uid(104)), 'cancelled';
    ASSERT (SELECT end_drift = '2 days' FROM task_metrics WHERE task_id = uid(105)), 'summer time starts in between';

    -- A linked task: title, description and due date come from the tool. The tool has no start date, so the local one stays
    INSERT INTO external_task (task_id, provider_account_id, external_id, external_key, title, description, due_at, status, status_group)
        VALUES (uid(100), uid(50), '10011', 'ABC-124', 'Titre Jira', 'Texte Jira', '2026-12-28 00:00', 'Open', 'open');
    UPDATE task SET description = 'local' WHERE id IN (uid(100), uid(101));
    SELECT * INTO v FROM task_overview WHERE id = uid(100);
    ASSERT v.title = 'Titre Jira' AND v.description = 'Texte Jira' AND v.planned_end_day_only AND v.end_drift = '1 day', v::text;
    ASSERT v.planned_start_at = '2026-12-29 09:00' AND NOT v.planned_start_day_only AND v.start_drift = '-15 min', v::text;
    SELECT * INTO v FROM task_overview WHERE id = uid(101);
    ASSERT v.title = 'By day' AND v.description = 'local', v::text;

    -- An empty description in the tool is shown empty: the local text must not look like the text of the tool
    UPDATE external_task SET description = NULL WHERE task_id = uid(100);
    ASSERT (SELECT description IS NULL FROM task_overview WHERE id = uid(100));

    -- A start date to come in the tool makes the task planned
    UPDATE external_task SET start_at = now() + interval '3 days' WHERE task_id = uid(71);
    ASSERT (SELECT work_state = 'planned' FROM task_overview WHERE id = uid(71));
END $$;

-- 13. One key field for every tool, and an open list of tools
INSERT INTO provider_account (id, user_id, provider, account_name) VALUES
    (uid(53), uid(1), 'todo', 'demo'), (uid(54), uid(1), 'planner', 'demo'), (uid(55), uid(1), 'future-tool', 'demo');  -- no migration for a new tool
SELECT refused($q$ INSERT INTO provider_account (id, user_id, provider, account_name) VALUES (uid(56), uid(1), 'Bad Name', 'demo') $q$, '23514');
INSERT INTO task (id, user_id, title, key, url) VALUES
    (uid(120), uid(1), 'Local', 'ABC-200', NULL), (uid(121), uid(1), 'x', NULL, NULL), (uid(122), uid(1), 'x', NULL, 'https://planner.example/typed'), (uid(123), uid(1), 'x', NULL, NULL);
INSERT INTO external_task (task_id, provider_account_id, external_id, external_key, title, url, status, status_group) VALUES
    (uid(121), uid(53), 'AAMk-long-id', 'AAMk-long-id', 'To Do',   NULL, 'notStarted', 'open'),
    (uid(122), uid(54), 'xqQg5FS2',     'xqQg5FS2',     'Planner', NULL, '0',          'open'),
    (uid(123), uid(55), '42',           'repo#42',      'Future',  'https://tool.example/42', 'open', 'open');
SELECT refused($q$ UPDATE external_task SET external_key = NULL WHERE task_id = uid(121) $q$, '23502');  -- a linked task always has a key
DO $$ BEGIN
    ASSERT (SELECT string_agg(coalesce(provider, 'local') || '=' || key, ' ' ORDER BY id) FROM task_overview WHERE id BETWEEN uid(120) AND uid(123))
         = 'local=ABC-200 todo=AAMk-long-id planner=xqQg5FS2 future-tool=repo#42';
    ASSERT (SELECT url = 'https://planner.example/typed' FROM task_overview WHERE id = uid(122)), 'the tool gives no link: the pasted one stays';
    -- The key changes in the tool (a Jira issue moved to another project): same task, same sessions
    UPDATE external_task SET external_key = 'XYZ-9' WHERE provider_account_id = uid(50) AND external_id = '10010';
    ASSERT (SELECT key = 'XYZ-9' AND work_time = '60 min' FROM task_overview WHERE id = uid(10));
END $$;

SELECT 'all rules hold' AS result;
