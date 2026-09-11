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
  **multiple times per host** - with different versions and instance names - to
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
`blcks-pki`) to enable TLS:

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

## Metrics (Prometheus exporter)

Set `postgres_standalone_exporter_enabled: true` to run
`prometheus-postgres-exporter` for the instance:

- Installs Debian's own package rather than a release binary, so the exporter
  brings the unit and the unprivileged account it runs as, and is updated with
  the machine.
- Builds the connection string from `postgres_standalone_superuser_name`,
  `postgres_standalone_superuser_password` and `postgres_standalone_port` and
  writes it to `/etc/default/prometheus-postgres-exporter` as `root:prometheus
  0640`, so only the account the unit runs as reads it. The caller states no
  DSN: the instance's identity and credential are already role variables, and
  stating them twice is how the two drift apart.
- Listens on `127.0.0.1:<postgres_standalone_exporter_port>` (9187 by default)
  and sends nothing anywhere. A shipper on the same machine scrapes it - see the
  `vector_service` role's `vector_service_scrape_endpoints`.
- Runs as the role's last step, after the superuser exists (the exporter
  authenticates as it, and a restore replaces the whole cluster including its
  roles) and after the provisioning marker is removed (a failure here must not
  make the next run restore over a cluster that is already live).
- Is stopped, disabled and has its connection string removed by an undeploy,
  before the instance is stopped, so it never scrapes an instance going down.

**At most one instance per host may enable it.** The Debian package ships one
unit and one environment file, so a second instance would take the first one's
readings away. The role asserts this: two instances in one play that both enable
the exporter fail the run.

## Backups (pgBackRest → S3)

Set `postgres_standalone_pgbackrest_enabled: true` to back the instance up to an
S3 bucket with [pgBackRest](https://pgbackrest.org/):

- Installs `pgbackrest`, enables PostgreSQL WAL archiving (`archive_mode = on`,
  `archive_command = pgbackrest … archive-push`) and restarts the instance once
  to activate it.
- Writes a host-wide `/etc/pgbackrest/pgbackrest.conf` plus a per-instance
  `/etc/pgbackrest/conf.d/<instance_id>.conf`. The S3 repository options are
  scoped to the instance's stanza section, so several instances on one host each
  get their own repository (and credentials) without clashing - they may share a
  single bucket because `repo_path` defaults to
  `/pgbackrest/<instance_id>/<version>`. The major version is part of the path
  because a backup can only be restored into a cluster of its own major version.
  The stanza file is `root:postgres 0640` as it holds the S3 secret and the
  repository passphrase.
- Encrypts the repository, always: backups and WAL are AES-256-CBC encrypted
  client side with `postgres_standalone_pgbackrest_cipher_pass`, so the bucket
  never holds readable data. The passphrase belongs to the repository, not the
  host - a replacement host must be given the same one to restore.
- Gives each passphrase a repository of its own: the role appends a short digest
  of the passphrase to `repo_path` (see `vars/main.yml`), so the repository is
  `<repo_path>/<digest>`. pgBackRest neither reads nor re-encrypts a repository
  written under a different passphrase, so without this segment a rotated
  passphrase would find a repository it cannot read: the run would only warn,
  `stanza-create` and the first backup would be skipped, and every backup the
  timers take would fail from then on. With it, the rotated instance initialises
  a repository of its own and takes a full backup into it, so it stays
  restorable; the backups of the retired passphrase stay in the bucket and are
  read with that passphrase. Two consequences to know about: retention is per
  repository, so a retired repository is expired by nothing and has to be
  removed by whoever no longer wants it, and a replacement host restores only
  what the passphrase it is given wrote - rotate the passphrase and lose the
  host before the next run takes its first backup, and the instance comes up
  empty.
- Runs `stanza-create` to initialise the repository, and on a repository that
  holds no backup yet takes the first full backup as the role's final step -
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
- Installs three systemd timers per instance - `pgbackrest-<instance_id>-full.timer`
  (weekly full), `pgbackrest-<instance_id>-diff.timer` (daily differential) and
  `pgbackrest-<instance_id>-incr.timer` (hourly incremental). The three moments are
  kept apart because they share the repository lock; a run that meets a held lock
  exits 50 and takes no backup.
- Retains backups by count: `postgres_standalone_pgbackrest_retention_full`,
  `_retention_diff` and `_retention_archive`. The oldest retained full backup is
  the far end of the recovery window, and the archive retention keeps the WAL that
  makes every point inside that window reachable, not only the moment each backup
  was taken. Full backups are weekly rather than daily because the window is
  measured in retained fulls, and a month of daily fulls is a month of whole copies
  of the cluster.
- Expires the repository when the stanza configuration changed. pgBackRest applies
  retention only at the end of a successful backup, so without this a lowered
  retention would wait for the next timer, a week away for a weekly full backup.

When enabled, `postgres_standalone_pgbackrest_s3_bucket`,
`postgres_standalone_pgbackrest_s3_key`,
`postgres_standalone_pgbackrest_s3_key_secret` and
`postgres_standalone_pgbackrest_cipher_pass` are required. For S3-compatible
stores (MinIO, localstack) override `…_s3_endpoint` and set `…_s3_uri_style: path`.

See `meta/argument_specs.yml` for all variables.

## Undeploy

Set `postgres_standalone_undeploy: true` to tell the role the instance must be
absent. The role then does no install and no converge. It:

- Stops and disables this instance's pgBackRest timers, before it stops the
  instance. A backup that starts now would hold the repository lock the final
  backup needs, and each later run of the timer could only fail against a
  stopped instance.
- Stops `postgresql@<version>-<instance>.service`.
- Writes `disabled` into the cluster's `start.conf` and reloads systemd. Debian
  starts a cluster from `start.conf`, not from a systemd enablement: the
  `postgresql-common` generator symlinks the unit for each cluster whose
  `start.conf` says `auto`, and the template unit has no `[Install]` section.
  With `disabled` the unit is no longer wanted at boot, and `pg_ctlcluster`
  refuses to start the cluster by hand.
- Takes a final backup with `pgbackrest --type=full --no-online`, if pgBackRest
  is enabled and the data directory holds a cluster. `--no-online` reads the
  files of the stopped cluster, which is why the instance is stopped first:
  pgBackRest refuses an offline backup while `postmaster.pid` is still there.
  The backup is a full one, so it stands on its own - a backup that depends on
  an earlier one dies when retention expires that one. A failed backup fails
  the run and the next run takes it again; the instance is stopped and disabled
  by then all the same.

Only this instance is touched. Each task names this instance's unit, its
`start.conf` and its own timers, and nothing the host shares - the apt
repository, the packages, the host-wide `/etc/pgbackrest/pgbackrest.conf` - is
removed. The other instances on the machine keep running.

The data directory, the stanza configuration and the backups stay. A run with
`postgres_standalone_undeploy` back to `false` writes `auto` into `start.conf`
again and starts the instance from the data that is still there.

Two checks keep the final backup from being skipped over data that is merely
not reachable. With `postgres_standalone_data_mount` set, the role fails, on a
deploy and on an undeploy alike, while nothing is mounted there; without the
mount a deploy would initialise the cluster on the root disk, and an undeploy
would read the empty directory as an instance without data. And an undeploy of
a cluster this host configured fails while its data directory is missing. An
instance that never got as far as `initdb` has neither, and nothing to back up.

An undeploy is applied more than once (it is reconciled, and a failed run is
retried), so a marker file `.blcks-undeployed` beside the data directory
records that the final backup was taken. Later runs then only re-assert that
the instance is stopped and disabled. A deploy removes the marker, because the
data it converges is no longer the data the last final backup holds.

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

A single instance with weekly/daily/hourly pgBackRest backups to S3:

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
