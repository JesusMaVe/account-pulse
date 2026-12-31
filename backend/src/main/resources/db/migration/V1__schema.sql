CREATE TABLE workspaces (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    slug       text NOT NULL UNIQUE,
    name       text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE api_keys (
    id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id    uuid NOT NULL REFERENCES workspaces,
    -- First characters of the key, to recognize it when revoking.
    prefix          text NOT NULL UNIQUE,
    key_hash        bytea NOT NULL UNIQUE,
    permission      text NOT NULL CHECK (permission IN ('ingestion', 'import')),
    allowed_origins text[] NOT NULL DEFAULT '{}',
    created_at      timestamptz NOT NULL DEFAULT now(),
    revoked_at      timestamptz
);

CREATE TABLE members (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    email      text NOT NULL UNIQUE,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE workspace_members (
    workspace_id uuid NOT NULL REFERENCES workspaces,
    member_id    uuid NOT NULL REFERENCES members,
    PRIMARY KEY (workspace_id, member_id)
);

-- first_* and last_* columns outlive the events they come from.
CREATE TABLE accounts (
    workspace_id    uuid NOT NULL REFERENCES workspaces,
    account_id      text NOT NULL,
    name            text,
    first_active_at timestamptz NOT NULL,
    last_active_at  timestamptz NOT NULL,
    PRIMARY KEY (workspace_id, account_id)
);

CREATE TABLE end_users (
    workspace_id    uuid NOT NULL REFERENCES workspaces,
    user_id         text NOT NULL,
    first_active_at timestamptz NOT NULL,
    PRIMARY KEY (workspace_id, user_id)
);

CREATE TABLE feature_first_uses (
    workspace_id  uuid NOT NULL,
    account_id    text NOT NULL,
    feature       text NOT NULL,
    first_used_at timestamptz NOT NULL,
    PRIMARY KEY (workspace_id, account_id, feature),
    FOREIGN KEY (workspace_id, account_id) REFERENCES accounts
);

CREATE TABLE events (
    workspace_id uuid NOT NULL REFERENCES workspaces,
    event_id     uuid NOT NULL,
    occurred_at  timestamptz NOT NULL,
    name         text NOT NULL,
    user_id      text NOT NULL,
    account_id   text NOT NULL,
    properties   jsonb NOT NULL DEFAULT '{}',
    received_at  timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (workspace_id, event_id, occurred_at)
) PARTITION BY RANGE (occurred_at);

-- Catches events whose month has no partition yet, so they are never lost.
CREATE TABLE events_default PARTITION OF events DEFAULT;

-- One row per account, end user, event name and UTC day. Event counts are sums;
-- active users are distinct user_id, which is why the end user is in the key.
CREATE TABLE daily_activity (
    workspace_id uuid NOT NULL,
    day          date NOT NULL,
    account_id   text NOT NULL,
    user_id      text NOT NULL,
    event_name   text NOT NULL,
    events       bigint NOT NULL,
    PRIMARY KEY (workspace_id, day, account_id, user_id, event_name)
);
CREATE INDEX daily_activity_by_account ON daily_activity (workspace_id, account_id, day);

-- Creates the missing monthly partitions between two dates. Events waiting in
-- the default partition are moved to the new one.
CREATE FUNCTION ensure_event_partitions(from_day date, to_day date) RETURNS int
LANGUAGE plpgsql AS $$
DECLARE
    month   date := date_trunc('month', from_day::timestamp)::date;
    part    text;
    lower_b timestamptz;
    upper_b timestamptz;
    created int := 0;
BEGIN
    -- API and worker may start at the same time.
    PERFORM pg_advisory_xact_lock(hashtext('ensure_event_partitions'));
    WHILE month <= to_day LOOP
        part := 'events_' || to_char(month, 'YYYY_MM');
        IF to_regclass(part) IS NULL THEN
            lower_b := month::timestamp AT TIME ZONE 'UTC';
            upper_b := (month + interval '1 month') AT TIME ZONE 'UTC';
            LOCK TABLE events IN ACCESS EXCLUSIVE MODE;
            EXECUTE format('CREATE TABLE %I (LIKE events INCLUDING DEFAULTS INCLUDING CONSTRAINTS)', part);
            EXECUTE format('WITH moved AS (DELETE FROM events_default WHERE occurred_at >= %L AND occurred_at < %L RETURNING *)
                            INSERT INTO %I SELECT * FROM moved', lower_b, upper_b, part);
            EXECUTE format('ALTER TABLE events ATTACH PARTITION %I FOR VALUES FROM (%L) TO (%L)', part, lower_b, upper_b);
            created := created + 1;
        END IF;
        month := (month + interval '1 month')::date;
    END LOOP;
    RETURN created;
END $$;

-- Recomputes the rollup from events. The lock makes the worker wait, and each
-- statement sees what was committed before it, so nothing is counted twice.
CREATE FUNCTION rebuild_daily_activity(ws uuid) RETURNS bigint
LANGUAGE plpgsql AS $$
DECLARE
    n bigint;
BEGIN
    LOCK TABLE daily_activity IN SHARE ROW EXCLUSIVE MODE;
    DELETE FROM daily_activity WHERE workspace_id = ws;
    INSERT INTO daily_activity (workspace_id, day, account_id, user_id, event_name, events)
    SELECT workspace_id, (occurred_at AT TIME ZONE 'UTC')::date, account_id, user_id, name, count(*)
    FROM events WHERE workspace_id = ws
    GROUP BY 1, 2, 3, 4, 5;
    GET DIAGNOSTICS n = ROW_COUNT;
    RETURN n;
END $$;
