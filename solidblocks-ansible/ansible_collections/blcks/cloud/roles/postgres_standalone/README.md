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

## TLS

Set `postgres_standalone_server_certificate` and
`postgres_standalone_server_certificate_key` (PEM strings, e.g. from
`solidblocks-pki`) to enable TLS:

- The certificate, key and (optionally) client CA are written next to the
  instance's config as `server.crt`, `server.key` and `client-ca.crt`, and
  `ssl = on` is configured.
- The remote-wide `pg_hba.conf` rules switch from `host` to `hostssl`, so
  **non-TLS remote connections are rejected**. Local socket (`peer`) and
  loopback rules are unchanged, keeping the role's own maintenance connections
  working.
- Additionally set `postgres_standalone_client_ca_certificate` to require
  client certificates: remote TLS connections then get
  `clientcert=verify-ca`, so clients must present a certificate signed by that
  CA **in addition to** `scram-sha-256` password authentication. Because
  PostgreSQL cannot enable TLS without a server certificate, the client CA
  option requires the server certificate options.

## Backups (pgBackRest → S3)

Set `postgres_standalone_pgbackrest_enabled: true` to back the instance up to an
S3 bucket with [pgBackRest](https://pgbackrest.org/):

- Installs `pgbackrest`, enables PostgreSQL WAL archiving (`archive_mode = on`,
  `archive_command = pgbackrest … archive-push`) and restarts the instance once
  to activate it.
- Writes a host-wide `/etc/pgbackrest/pgbackrest.conf` plus a per-instance
  `/etc/pgbackrest/conf.d/<instance_id>.conf`. The S3 repository options are
  scoped to the instance's stanza section, so several instances on one host each
  get their own repository (and credentials) without clashing — they may share a
  single bucket because `repo_path` defaults to
  `/pgbackrest/<instance_id>/<version>`. The major version is part of the path
  because a backup can only be restored into a cluster of its own major version.
  The stanza file is `root:postgres 0640` as it holds the S3 secret and the
  repository passphrase.
- Encrypts the repository, always: backups and WAL are AES-256-CBC encrypted
  client side with `postgres_standalone_pgbackrest_cipher_pass`, so the bucket
  never holds readable data. The passphrase belongs to the repository, not the
  host — a replacement host must be given the same one to restore, and changing
  it makes the existing backups unreadable.
- Runs `stanza-create` to initialise the repository, and on a repository that
  holds no backup yet takes the first full backup as the role's final step —
  otherwise the repository would hold archived WAL with no base backup to apply
  it to until the first scheduled full run, and a host replacement in that
  window would come up empty. It runs last so that a failing backup cannot cost
  the instance its configuration, its timers or its superuser.
- Refuses to continue when the repository cannot be read at all (unreachable
  endpoint, rejected key, wrong passphrase) **and** no local cluster exists,
  because an unreadable repository is indistinguishable from "no backup yet" and
  the role would otherwise start an empty cluster. With a cluster already on
  disk it only warns and keeps converging the instance's configuration.
- Restores automatically on a replacement host: if the instance is still being
  provisioned but the repository already holds a backup for its stanza,
  the role stops the freshly created cluster, runs a `--delta restore`, starts it
  so it recovers the prior data, and waits for it to leave recovery. An
  already-provisioned cluster is never touched, so re-runs against a live
  instance stay idempotent. "Still being provisioned" is tracked with a marker
  file that only a completed run removes, so a run that aborts after creating
  the cluster is retried rather than leaving an empty instance behind.
- Installs two systemd timers per instance — `pgbackrest-<instance_id>-full.timer`
  (daily full) and `pgbackrest-<instance_id>-incr.timer` (hourly incremental).
  The incremental schedule defaults to `:30` past each hour so it never collides
  with the daily full's repository lock.

When enabled, `postgres_standalone_pgbackrest_s3_bucket`,
`postgres_standalone_pgbackrest_s3_key`,
`postgres_standalone_pgbackrest_s3_key_secret` and
`postgres_standalone_pgbackrest_cipher_pass` are required. For S3-compatible
stores (MinIO, localstack) override `…_s3_endpoint` and set `…_s3_uri_style: path`.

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
| `postgres_standalone_server_certificate` | `""` | PEM server certificate; when set (with the key), remote connections require TLS. |
| `postgres_standalone_server_certificate_key` | `""` | PEM private key for the server certificate. |
| `postgres_standalone_client_ca_certificate` | `""` | PEM client CA; when set, remote TLS connections require a client cert signed by it. |
| `postgres_standalone_pgbackrest_enabled` | `false` | Set up pgBackRest backups to S3 (see above). |
| `postgres_standalone_pgbackrest_s3_bucket` | _(required if enabled)_ | Target S3 bucket. |
| `postgres_standalone_pgbackrest_s3_key` | _(required if enabled)_ | S3 access key id. |
| `postgres_standalone_pgbackrest_s3_key_secret` | _(required if enabled)_ | S3 secret access key. |
| `postgres_standalone_pgbackrest_cipher_pass` | _(required if enabled)_ | Passphrase for the repository encryption; fixed for the repository's lifetime. |
| `postgres_standalone_pgbackrest_s3_region` | `eu-central-1` | S3 region. |
| `postgres_standalone_pgbackrest_s3_endpoint` | `s3.<region>.amazonaws.com` | S3 endpoint host. |
| `postgres_standalone_pgbackrest_s3_uri_style` | `host` | S3 addressing; `path` for most S3-compatible stores. |
| `postgres_standalone_pgbackrest_repo_path` | `/pgbackrest/<instance_id>/<version>` | Path prefix inside the bucket. |
| `postgres_standalone_pgbackrest_retention_full` | `2` | Number of full backups to retain. |
| `postgres_standalone_pgbackrest_full_on_calendar` | `*-*-* 02:00:00` | OnCalendar for the daily full backup. |
| `postgres_standalone_pgbackrest_incr_on_calendar` | `*-*-* *:30:00` | OnCalendar for the hourly incremental backup. |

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

A single instance with daily/hourly pgBackRest backups to S3:

```yaml
- hosts: all
  roles:
    - role: blcks.cloud.postgres_standalone
      vars:
        postgres_standalone_instance_id: alpha
        postgres_standalone_base_data_dir: /data/postgres
        postgres_standalone_superuser_password: "{{ vault_alpha_password }}"
        postgres_standalone_pgbackrest_enabled: true
        postgres_standalone_pgbackrest_s3_bucket: blcks-alpha-backups
        postgres_standalone_pgbackrest_s3_region: eu-central-1
        postgres_standalone_pgbackrest_s3_key: "{{ vault_s3_key }}"
        postgres_standalone_pgbackrest_s3_key_secret: "{{ vault_s3_key_secret }}"
        postgres_standalone_pgbackrest_cipher_pass: "{{ vault_alpha_cipher_pass }}"
```

The superuser is created as the very last step, after any restore: a restore
replaces the whole cluster, including its roles.
