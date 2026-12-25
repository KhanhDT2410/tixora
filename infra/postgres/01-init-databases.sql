\set ON_ERROR_STOP on
\set app_password ''
\set keycloak_password ''
\getenv app_password TIXORA_DB_PASSWORD
\getenv keycloak_password KEYCLOAK_DB_PASSWORD

SELECT length(:'app_password') > 0
   AND length(:'keycloak_password') > 0
   AND :'app_password' <> :'keycloak_password' AS valid_credentials
\gset
\if :valid_credentials
\else
DO $$ BEGIN
    RAISE EXCEPTION 'TIXORA_DB_PASSWORD and KEYCLOAK_DB_PASSWORD must be nonempty and distinct';
END $$;
\endif

CREATE ROLE tixora_app LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS PASSWORD :'app_password';
CREATE ROLE keycloak_app LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS PASSWORD :'keycloak_password';
\unset app_password
\unset keycloak_password

CREATE DATABASE tixora_app OWNER tixora_app;
CREATE DATABASE keycloak OWNER keycloak_app;

-- In PostgreSQL, PUBLIC privileges apply to every role.
REVOKE ALL PRIVILEGES ON DATABASE tixora_app, keycloak FROM PUBLIC;
REVOKE CONNECT, TEMPORARY ON DATABASE postgres, template1 FROM PUBLIC;

\connect tixora_app
REVOKE ALL PRIVILEGES ON SCHEMA public FROM PUBLIC;

\connect keycloak
REVOKE ALL PRIVILEGES ON SCHEMA public FROM PUBLIC;
