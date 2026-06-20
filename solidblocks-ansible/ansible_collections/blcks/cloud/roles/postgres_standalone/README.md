# `postgres_standalone` role

Installs PostgreSQL on a Debian host from the official PostgreSQL (PGDG) apt
repository (<https://www.postgresql.org/download/linux/debian/>) and creates a
**named instance** (cluster) at a custom data directory, managed by its own
systemd unit.

Key behaviours:

- The package's default `main` cluster is **never created** (via
  `create_main_cluster = false`) and its service is **masked**, so it can never
  start.
- Each instance is a Debian cluster `postgresql@<version>-<instance>`, created
  with `pg_createcluster --start-conf auto`, so it is managed and started on
  boot by the per-cluster systemd unit `postgresql@<version>-<instance>.service`.
- The role sets `allow_duplicates: true` and is idempotent, so it can be applied
  **multiple times per host** — with different versions and instance names — to
  run several PostgreSQL instances (and major versions) side by side.
- The instance is made **reachable over the network**: `listen_addresses` is set
  (default all interfaces), a superuser role (default `rds`) is created with the
  configured password, and `pg_hba.conf` is opened for remote `scram-sha-256`
  authentication.

The role only supports Debian-family systems and fails fast on anything else. It
uses the `community.postgresql` collection (a dependency of this collection) and
installs `python3-psycopg2` on the target.

## Role variables

| Variable | Default | Description |
| --- | --- | --- |
| `postgres_standalone_instance_id` | _(required)_ | Name of the cluster/instance to create. |
| `postgres_standalone_base_data_dir` | _(required)_ | Base dir; data lives in `<base>/<instance_id>/<version>`. |
| `postgres_standalone_superuser_password` | _(required)_ | Password for the superuser role. |
| `postgres_standalone_superuser_name` | `rds` | Name of the superuser role to create. |
| `postgres_standalone_version` | `18` | PostgreSQL major version to install. |
| `postgres_standalone_port` | `5432` | TCP port the instance listens on. |
| `postgres_standalone_listen_address` | `*` | `listen_addresses` value; `*` binds all interfaces. |

## Example playbook

Two instances of different major versions on one host:

```yaml
- hosts: all
  roles:
    - role: blcks.cloud.postgres_standalone
      vars:
        postgres_standalone_version: 18
        postgres_standalone_instance_id: alpha
        postgres_standalone_base_data_dir: /data/postgres
        postgres_standalone_port: 5432
        postgres_standalone_superuser_password: "{{ vault_alpha_password }}"
    - role: blcks.cloud.postgres_standalone
      vars:
        postgres_standalone_version: 17
        postgres_standalone_instance_id: beta
        postgres_standalone_base_data_dir: /data/postgres
        postgres_standalone_port: 5433
        postgres_standalone_superuser_password: "{{ vault_beta_password }}"
```
