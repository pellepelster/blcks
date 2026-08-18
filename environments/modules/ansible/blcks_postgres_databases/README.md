# `blcks_postgres_databases` role

Provisions application databases in a PostgreSQL instance: one login role per
entry in `blcks_postgres_databases`, owning its database, with the password taken
from `blcks_postgres_databases_passwords`.

Key behaviours:

- Connects as the `postgres` OS user over the local unix socket, so it needs
  neither the instance superuser password nor TCP/TLS access;
  `blcks_postgres_databases_port` only selects the instance. Run it after
  `blcks.cloud.postgres_standalone` on the same host.
- Owner roles are plain `LOGIN` roles (no SUPERUSER/CREATEDB/CREATEROLE); the
  owner owning its database is what lets schema migrations (Liquibase,
  Keycloak) run without extra grants.
- All database privileges are revoked from `PUBLIC`, so a role can only reach
  its own database even though the instance's pg_hba allows any user/database
  pair.
- Create/alter only and safe after a pgBackRest restore: existing roles and
  databases are altered into shape (e.g. the password reasserted), and entries
  removed from the list are **never dropped** - deletion stays a manual
  operation.

See `meta/argument_specs.yml` for all variables.
