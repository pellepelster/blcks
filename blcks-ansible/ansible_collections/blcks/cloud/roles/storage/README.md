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

See `meta/argument_specs.yml` for all variables.
