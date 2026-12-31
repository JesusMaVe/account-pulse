# PostgreSQL hides every Workspace but one

All Workspaces share the same tables, so a query that forgets its `workspace_id` filter would show one customer the data of another. Every query still filters, and Row Level Security is a second barrier: each transaction names its Workspace with `set_config('app.workspace', ..., true)`, and customer tables show only its rows. With none set they look empty.

- **The application does not act as the owner.** Policies do not apply to the owner of a table, so connections start with `SET ROLE accountpulse_app`, a role that owns nothing. Migrations and `bin/admin` act as the owner because they need every Workspace.
- **The setting lasts one transaction**, so a pooled connection cannot carry it to the next request. The worker stores each Workspace in its own transaction.
- **What it does not stop:** someone able to run any SQL could undo it with `RESET ROLE`. Preventing that needs a separate login with its own password, and one more secret to manage in every environment. The barrier is against our own mistakes; queries only take input as parameters.
- **Without a policy:** `workspaces` and `api_keys`, which are read to find out the Workspace, and `workspace_members`, which nothing uses yet and the application cannot read. A test fails if another table with a `workspace_id` lacks one.
