# `storage` role

Mounts a block device as the host's storage volume: creates a filesystem on
`storage_device` **unless it already carries one**, mounts it at
`storage_mount_point` (default `/mount/storage`) and persists the mount in
`/etc/fstab`.

Key behaviours:

- An existing filesystem is **never overwritten** (`force: false`), so applying
  the role to a host whose volume already holds data is safe and idempotent.
- The mount is persistent: `ansible.posix.mount` with `state: mounted` writes
  the fstab entry and mounts it in one step.
- Prefer a stable device path (e.g. `/dev/disk/by-id/scsi-0HC_Volume_<id>` for a
  Hetzner volume) over `/dev/sdX`, which can change across reboots.

See `meta/argument_specs.yml` for all variables.
