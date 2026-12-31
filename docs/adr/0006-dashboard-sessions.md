# Dashboard sessions live in the API's memory

Members sign in with an email and a password, and Spring Security keeps the session on the server. There is a single instance of the API, and Redis can lose its data at any time, so sessions stay in memory. **A deployment signs everyone out.** With a second instance they would have to move to PostgreSQL.

- `bin/admin` creates members and generates their passwords. There is no sign-up, and every member has the same read-only role.
- Every request checks in the database that the member belongs to the workspace, so removing one takes effect at once. A workspace they cannot see answers 404, the same as one that does not exist.
- Resetting a password does not end the sessions that are already open.
- `DEMO_MEMBER` is the email of a member that anyone can sign in as with one click. They see only the workspaces that member belongs to, so it must never be added to a real one.
- Session and CSRF cookies are `HttpOnly`, `Secure` and `SameSite=Lax`. The page gets the CSRF token from `/api/session`. Docker Compose turns `Secure` off because Safari does not send those cookies to `http://localhost`.
- Each email can try 10 passwords at once and then one per second. This limit needs Redis, like the one for events.
