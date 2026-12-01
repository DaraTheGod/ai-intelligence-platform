# Local database setup

No Docker is used. The platform runs on your own PostgreSQL 18 (`DECISIONS.md` #27, #32).

## Each work session: start PostgreSQL

```powershell
.\scripts\start-postgres.ps1 status   # is it running?
.\scripts\start-postgres.ps1 start    # start it (waits until ready)
.\scripts\start-postgres.ps1 stop     # stop it cleanly when you're done
```

This uses `pg_ctl`, which comes with PostgreSQL. It does not create a Windows service and does not need administrator rights.

## Once only: create the app role and databases

```powershell
psql -U postgres -h localhost -f scripts\db\create-local-databases.sql
```

1. psql asks for the **`postgres` superuser password**. This is the one you chose when you installed PostgreSQL.
2. The script asks you to **choose a new password for `aiplatform_app`**, typed twice at a hidden prompt.
3. Put that same password in your local `.env` as `DB_PASSWORD`. Never paste it into chat.

| Created | Purpose |
|---|---|
| Role `aiplatform_app` | Login used by the application. Not a superuser; cannot create databases or roles. |
| Database `aiplatform` | Development data (real synced catalogue) |
| Database `aiplatform_test` | Automated tests. **May be wiped by tests at any time.** |

Existing databases (e.g. `employees`) are not touched. Only `aiplatform_app` (and superusers) can connect to the two new databases.

**If the hidden password prompt doesn't appear:**
1. Run `psql -U postgres -h localhost`.
2. Type `\password aiplatform_app`.
3. Type `\q` to quit.

## Test-database safety (P-13)

The test suite refuses to run unless:
- the database name ends in `_test`
- the host is `localhost` or `127.0.0.1`

So tests can never wipe `aiplatform` or `employees`.
