-- =============================================================================
-- One-time local database setup for the AI Intelligence Platform
-- -----------------------------------------------------------------------------
-- WHO RUNS THIS: the project owner, once, as the PostgreSQL superuser "postgres".
-- HOW:           psql -U postgres -h localhost -f scripts\db\create-local-databases.sql
--
-- WHAT IT DOES:
--   1. Creates a login role "aiplatform_app" for the application.
--      It is NOT a superuser and cannot create databases or other roles.
--   2. Asks you to type a password for that role at a HIDDEN prompt.
--      The password is never written to this file, to the screen or to chat.
--   3. Creates two databases owned by that role:
--        aiplatform       -> the development database (real synced data)
--        aiplatform_test  -> the test database (automated tests may wipe it)
--   4. Stops any other role from connecting to these two databases.
--
-- WHAT IT DOES NOT DO:
--   - It does not touch any existing database (for example "employees").
--   - It does not change server settings, pg_hba.conf or Windows services.
--
-- SAFE TO RE-RUN: each step checks first and skips if the item already exists.
-- Re-running will ask for the password again (this resets it).
-- =============================================================================

\set ON_ERROR_STOP on

-- 1. Application role (created only if missing) -------------------------------
SELECT 'CREATE ROLE aiplatform_app LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT'
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'aiplatform_app')
\gexec

-- 2. Password at a hidden prompt ----------------------------------------------
\echo ''
\echo 'Choose a password for the application role "aiplatform_app".'
\echo 'You will type it twice. Nothing is shown while you type.'
\echo 'Afterwards, put the same password in your local .env file as DB_PASSWORD.'
\password aiplatform_app

-- 3. Databases (created only if missing) --------------------------------------
--    TEMPLATE template0 + UTF8 = clean database with Unicode text (needed for
--    model names and descriptions in many languages, including Khmer).
SELECT 'CREATE DATABASE aiplatform OWNER aiplatform_app TEMPLATE template0 ENCODING ''UTF8'''
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = 'aiplatform')
\gexec

SELECT 'CREATE DATABASE aiplatform_test OWNER aiplatform_app TEMPLATE template0 ENCODING ''UTF8'''
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = 'aiplatform_test')
\gexec

-- 4. Only the app role (and superusers) may connect ---------------------------
REVOKE CONNECT ON DATABASE aiplatform      FROM PUBLIC;
REVOKE CONNECT ON DATABASE aiplatform_test FROM PUBLIC;
GRANT  CONNECT ON DATABASE aiplatform      TO aiplatform_app;
GRANT  CONNECT ON DATABASE aiplatform_test TO aiplatform_app;

-- 5. Show the result -----------------------------------------------------------
\echo ''
\echo 'Done. Created/verified:'
SELECT datname AS database, pg_get_userbyid(datdba) AS owner, pg_encoding_to_char(encoding) AS encoding
FROM pg_database
WHERE datname IN ('aiplatform', 'aiplatform_test')
ORDER BY datname;
