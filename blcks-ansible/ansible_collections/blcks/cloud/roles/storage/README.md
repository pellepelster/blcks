# `storage` role

Mounts a block device as the host's storage volume: creates a filesystem on
`storage_volume_device` **unless it already carries one**, mounts it at
`storage_volume_dir` (default `/storage/volume`) and persists the mount in
`/etc/fstab`.

Key behaviours:

- An existing filesystem is **never overwritten** (`force: false`), so applying
  the role to a host whose volume already holds data is safe and idempotent.
- The mount is persistent: `ansible.posix.mount` with `state: mounted` writes
  the fstab entry and mounts it in one step.
- Prefer a stable device path (e.g. `/dev/disk/by-id/scsi-0HC_Volume_<id>` for a
  Hetzner volume) over `/dev/sdX`, which can change across reboots.
- The role verifies the outcome: it fails unless `storage_volume_dir` ends up
  as a filesystem actually mounted from `storage_volume_device` (the mount
  module alone reports ok when a foreign filesystem shadows the mount dir).
- `storage_local_dir` and `storage_volume_dir` must not lie inside each other:
  the role refuses to run otherwise, because the volume mount would shadow
  local data (or the local dir end up on the volume).

## Ephemeral local storage migration

When the host's local disk does not survive a rebuild, `storage_local_snapshot`
migrates `storage_local_dir` via the volume:

- `storage_local_snapshot: true` copies all data from `storage_local_dir` to
  `<storage_volume_dir>/snapshot` with `rsync --archive --hard-links --acls
  --xattrs --numeric-ids`, preserving permissions, ownership, timestamps, hard
  links, ACLs and extended attributes. A separate `rsync --checksum --dry-run`
  pass then re-reads every byte on both sides and the role fails unless the
  snapshot is identical. The role **fails when the snapshot directory already
  exists**: a snapshot may be the only copy that survives the host, so it is
  taken exactly once and never overwritten. Run this before the host goes away.
- `storage_local_snapshot: false` (the default) restores the snapshot into
  `storage_local_dir` when the volume holds one **and** the local directory is
  empty or missing - i.e. on the replacement host the volume was moved to - and
  verifies the restore with the same checksum pass. A local directory that
  already holds data is never touched; the snapshot stays on the volume.

See `meta/argument_specs.yml` for all variables.
