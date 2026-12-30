-- Lot 5: changes proposed to an external tool. One table is both the approval list and the send queue.

CREATE TABLE outbound_change (
    id                  uuid        PRIMARY KEY,
    task_id             uuid        NOT NULL REFERENCES task,
    provider_account_id uuid        NOT NULL REFERENCES provider_account,
    kind                text        NOT NULL CHECK (kind IN ('update-field', 'create-task', 'log-time')),
    field               text,                          -- for update-field
    old_value           jsonb,                         -- shown before the decision
    new_value           jsonb       NOT NULL,
    seen_version        text,                          -- version of the external task when it was proposed
    state               text        NOT NULL DEFAULT 'proposed'
                        CHECK (state IN ('proposed', 'approved', 'rejected', 'stale', 'sent', 'failed')),
    proposed_at         timestamptz NOT NULL DEFAULT now(),
    decided_by          uuid        REFERENCES app_user,
    decided_at          timestamptz,
    sent_at             timestamptz,
    attempts            integer     NOT NULL DEFAULT 0,
    next_attempt_at     timestamptz,
    last_error          text,
    CHECK ((kind = 'update-field') = (field IS NOT NULL)),
    -- Nothing is sent without a decision and its author.
    CHECK (state NOT IN ('approved', 'rejected', 'sent', 'failed') OR (decided_by IS NOT NULL AND decided_at IS NOT NULL)),
    CHECK ((state = 'sent') = (sent_at IS NOT NULL))
);
CREATE INDEX outbound_change_queue_idx  ON outbound_change (next_attempt_at) WHERE state = 'approved';
CREATE INDEX outbound_change_review_idx ON outbound_change (task_id) WHERE state IN ('proposed', 'stale');

-- Next change to send. Several instances can run it together: each takes another row.
--   SELECT * FROM outbound_change
--   WHERE state = 'approved' AND (next_attempt_at IS NULL OR next_attempt_at <= now())
--   ORDER BY decided_at LIMIT 1 FOR UPDATE SKIP LOCKED;
