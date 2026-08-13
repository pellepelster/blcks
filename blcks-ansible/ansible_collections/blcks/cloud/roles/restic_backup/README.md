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
  password — clean it up (or keep it as an archive) deliberately. The truncated
  hash only reveals whether two repositories share a password, never the
  password itself.
- Retention (`restic forget --prune`) runs in the same oneshot service after
  the backup, so a failing backup never expires the snapshots needed to recover
  from it.
- The role may be applied several times per host with different
  `restic_backup_name`s to run independent backup jobs; each job gets its own
  environment file (`/etc/restic/<name>.env`, root-only — it holds the
  password and the S3 credentials) and systemd units.

Restore manually with the same environment, e.g.
`. /etc/restic/<name>.env && restic restore latest --target /`.

See `meta/argument_specs.yml` for all variables.
