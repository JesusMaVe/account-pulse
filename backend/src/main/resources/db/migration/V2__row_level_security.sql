-- The API and the worker act as this role (see application.yaml). It owns nothing, so the policies apply to it. The
-- owner still skips them: migrations and bin/admin need to see every workspace.
DO $$
BEGIN
    -- Roles belong to the whole server, so another database may have created it.
    IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'accountpulse_app') THEN
        CREATE ROLE accountpulse_app NOLOGIN NOBYPASSRLS;
    END IF;
END $$;
GRANT accountpulse_app TO CURRENT_USER;

GRANT SELECT ON workspaces, api_keys TO accountpulse_app;
-- Nothing is granted on the partitions: reading one directly would skip the policy of events.
GRANT SELECT, INSERT, UPDATE ON accounts, end_users, feature_first_uses, daily_activity, events TO accountpulse_app;

-- The workspace of the current transaction, or null, which matches no row.
CREATE FUNCTION current_workspace() RETURNS uuid
LANGUAGE sql STABLE PARALLEL SAFE
RETURN nullif(current_setting('app.workspace', true), '')::uuid;

ALTER TABLE accounts ENABLE ROW LEVEL SECURITY;
ALTER TABLE end_users ENABLE ROW LEVEL SECURITY;
ALTER TABLE feature_first_uses ENABLE ROW LEVEL SECURITY;
ALTER TABLE daily_activity ENABLE ROW LEVEL SECURITY;
ALTER TABLE events ENABLE ROW LEVEL SECURITY;
CREATE POLICY one_workspace ON accounts USING (workspace_id = (SELECT current_workspace()));
CREATE POLICY one_workspace ON end_users USING (workspace_id = (SELECT current_workspace()));
CREATE POLICY one_workspace ON feature_first_uses USING (workspace_id = (SELECT current_workspace()));
CREATE POLICY one_workspace ON daily_activity USING (workspace_id = (SELECT current_workspace()));
CREATE POLICY one_workspace ON events USING (workspace_id = (SELECT current_workspace()));

-- The worker creates partitions, which only the owner can do.
ALTER FUNCTION ensure_event_partitions(date, date) SECURITY DEFINER SET search_path = public, pg_temp;
REVOKE EXECUTE ON FUNCTION ensure_event_partitions(date, date), rebuild_daily_activity(uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION ensure_event_partitions(date, date) TO accountpulse_app;
