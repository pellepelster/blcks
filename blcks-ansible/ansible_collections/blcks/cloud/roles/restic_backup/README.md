# `restic_backup` role

Backs up a set of paths to an encrypted [restic](https://restic.net/)
repository in an S3 bucket: installs restic, initialises the repository if it
does not exist yet and installs a systemd timer (`restic-<name>.timer`) that
runs the backup and applies the retention policy after every successful run.

Key behaviours:

- **The repository is always encrypted** with `restic_backup_password`; the S3
  bucket only ever sees ciphertext.
- **A password change lands in a new repository**: the default repository path
  is `/restic/<name>/<sha256(password)[:16]>`, so a rotated password
  initialises a fresh repository at a new path instead of failing against the
  old one. The old repository stays untouched and remains readable with the old
  password - clean it up (or keep it as an archive) deliberately. The truncated
  hash only reveals whether two repositories share a password, never the
  password itself.
- Retention (`restic forget --prune`) runs in the same oneshot service after
  the backup, so a failing backup never expires the snapshots needed to recover
  from it. It keeps 7 daily, 4 weekly and 12 monthly snapshots and no hourly
  ones, so the runs of one day are thinned to what those counts name. A job that
  runs several times a day keeps its hours by naming how many of them in
  `restic_backup_keep_hourly`.
- **A backup and a restore of one job never run together**: both go through
  `/usr/local/sbin/restic-<name>`, which takes a lock of that job. restic does
  not prevent it on its own - a backup and a restore both take a shared
  repository lock - and a backup taken during a restore would snapshot a
  directory that is half restored. Two different jobs still run at the same
  time, and a command that only reads (`snapshots`, `cat`) takes no lock.
- **A path that holds nothing is never backed up**: a backup run leaves out a
  path that does not exist, or that is a directory with no entries, and takes no
  snapshot at all when none of its paths hold anything. A machine that lost its
  data would otherwise snapshot the loss, and that snapshot - being the newest of
  that path - is the one a restore reads.

  The trade is deliberate: emptying a backup path on purpose is not recorded, so
  the last snapshot that held something stays, and the next apply restores it.
- **A path that holds nothing is restored on apply**: when a backup path holds
  nothing by the same test, and the repository has a snapshot of it, the role
  restores the latest snapshot of that path before it installs the timer. A
  replacement machine therefore comes back with its data. A path that holds
  anything is left as it is, and a path with no snapshot yet is a job that never
  ran.

## Several jobs on one host

Apply the role once per backup job. Each job needs a `restic_backup_name` of
its own, and then keeps its own paths, its own schedule and its own repository:

```
environment file       /etc/restic/<name>.env     (root only: password and keys)
command                /usr/local/sbin/restic-<name>
units                  restic-<name>.service, restic-<name>.timer
repository path        <bucket>/restic/<name>/<sha256(password)[:16]>
```

Two jobs with one name would share all of that, and the second application
would silently replace the first. The role therefore fails a play that applies
one name twice to a host.

```yaml
roles:
  - role: blcks.cloud.restic_backup
    restic_backup_name: documents
    restic_backup_paths: [/srv/documents]
    restic_backup_on_calendar: "*-*-* 01:00:00 UTC"
    # ... bucket, keys and password
  - role: blcks.cloud.restic_backup
    restic_backup_name: pictures
    restic_backup_paths: [/srv/pictures]
    restic_backup_on_calendar: "*-*-* 02:00:00 UTC"
    # ... bucket, keys and password
```

## Restore

The role restores a path that holds nothing on its own (see above). Restore
anything else by hand.

Each job installs `/usr/local/sbin/restic-<name>`, which runs restic against
the repository of that job with the settings the backup used. Restore one job
without touching the others:

```
sudo restic-documents snapshots
sudo restic-documents restore latest --target /
```

Give `--target` a different directory to restore beside the live data.

See `meta/argument_specs.yml` for all variables.
