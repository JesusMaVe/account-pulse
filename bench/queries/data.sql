-- 2 million events: one workspace with 500 accounts and about 25,000 end users over 13 months, always the same.
-- A second workspace holds 200,000 more, so that filtering by workspace matters.
\set ON_ERROR_STOP on
SELECT setseed(0.42);
INSERT INTO workspaces (slug, name) VALUES ('demo', 'Benchmark'), ('other', 'Other');
SELECT ensure_event_partitions((now() - interval '13 months')::date, (now() + interval '1 month')::date);

-- A few accounts are large and most are small.
CREATE TEMP TABLE members AS
SELECT row_number() OVER () AS n, 'account-' || a AS account_id, 'user-' || a || '-' || u AS user_id
FROM generate_series(1, 500) a, generate_series(1, 5 + (7500 / (a + 25))) u;
CREATE UNIQUE INDEX ON members (n);
ANALYZE members;

INSERT INTO events (workspace_id, event_id, occurred_at, name, user_id, account_id)
SELECT (SELECT id FROM workspaces WHERE slug = e.slug), gen_random_uuid(), e.at,
       (ARRAY['session.started', 'session.started', 'session.started', 'note.created', 'note.created', 'dashboard.viewed',
              'comment.added', 'report.exported', 'template.used', 'member.invited'])[e.kind], m.user_id, m.account_id
FROM (SELECT CASE WHEN i <= 2000000 THEN 'demo' ELSE 'other' END AS slug,
             now() - random() * interval '395 days' AS at, 1 + floor(random() * 10)::int AS kind,
             1 + floor(random() * (SELECT count(*) FROM members))::int AS n
      FROM generate_series(1, 2200000) i OFFSET 0) e
JOIN members m USING (n);

INSERT INTO accounts SELECT workspace_id, account_id, null, min(occurred_at), max(occurred_at) FROM events GROUP BY 1, 2;
INSERT INTO end_users SELECT workspace_id, user_id, min(occurred_at) FROM events GROUP BY 1, 2;
INSERT INTO feature_first_uses SELECT workspace_id, account_id, name, min(occurred_at) FROM events GROUP BY 1, 2, 3;
SELECT rebuild_daily_activity(id) FROM workspaces;
VACUUM ANALYZE;
