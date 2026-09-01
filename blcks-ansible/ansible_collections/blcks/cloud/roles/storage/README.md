# `storage` role

Prepares the host's two storage roots and mounts its volume: creates a filesystem
on `storage_volume_device` **unless it already carries one**, mounts it at
`storage_volume_dir` and persists the mount in `/etc/fstab`.

The roots are where the storage layout starts - `storage_local_dir` for storage
attached to the machine, `storage_volume_dir` for storage attached over the
network - and the role creates `data` and `backup` below each:

```
<root>/data      live data - what a service reads and writes while it runs
<root>/backup    backup repositories - what a restore reads
```

The full layout, and what keeps two things from ever landing on one path, is in
[doc/architecture/STORAGE.md](../../../../../../doc/architecture/STORAGE.md).

Key behaviours:

- `storage_volume_device` is required: a machine's volume storage is not optional,
  and a root that is silently a directory on the local disk is the failure this
  prevents. A device path is assigned when the volume is created, so a caller
  provisioning the machine resolves it from the machine when the roles are
  assembled rather than stating one up front.
- `storage_volume_dir` and `storage_local_dir` are required too, and the role
  declares no default for either. The roots are where the caller's layout starts,
  and a default here would be a path built inside the role - the same two roots
  spelled once here and once where every path below them is derived. `StorageRole`
  fills them from `StorageConstants`; a playbook applying the role by hand passes
  them itself.
- The directories below the volume root are created only once the volume is
  verifiably mounted. Made under an absent mount they would live on the root disk,
  where the next successful mount hides them along with everything written there.
- An existing directory is never replaced, so a root that already holds data keeps
  it; only ownership and permissions are asserted.

- An existing filesystem is **never overwritten** (`force: false`), so applying
  the role to a host whose volume already holds data is safe and idempotent.
- The mount is persistent: `ansible.posix.mount` with `state: mounted` writes
  the fstab entry and mounts it in one step.
- Prefer a stable device path (e.g. `/dev/disk/by-id/scsi-0HC_Volume_<id>` for a
  Hetzner volume) over `/dev/sdX`, which can change across reboots.
- The role verifies the outcome twice: once before writing anything below the
  volume root, and again as its **last task**, so the run only reports success
  when `storage_volume_dir` really is a path mounted from `storage_volume_device`
  (the mount module alone reports ok when a foreign filesystem shadows the mount
  dir). Anything the run did to the mount in between shows up there rather than
  as data written to a disk that goes with the machine.
- A missing `storage_volume_device` fails the run outright, before anything is
  created.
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

## Facts

The role is the one place `data` and `backup` are joined onto a root. It sets:

| fact                        | value                          |
| --------------------------- | ------------------------------ |
| `storage_volume_data_dir`   | `<storage_volume_dir>/data`    |
| `storage_volume_backup_dir` | `<storage_volume_dir>/backup`  |
| `storage_local_data_dir`    | `<storage_local_dir>/data`     |
| `storage_local_backup_dir`  | `<storage_local_dir>/backup`   |

Other roles take their paths finished, built from these - never by joining
`/data` onto a directory of their own.

See `meta/argument_specs.yml` for all variables.
