-- bin/admin generates the passwords.
ALTER TABLE members ADD COLUMN password_hash text NOT NULL;
ALTER TABLE members ADD CHECK (email = lower(email));

GRANT SELECT ON members, workspace_members TO accountpulse_app;
