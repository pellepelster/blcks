# `storage` role

Prepares a machine's storage root. A machine has at most two, and the type is the
first thing a path says:

- **`local`** - storage attached to the machine itself. It lives and dies with the
  machine.
- **`volume`** - storage attached over the network. It survives the machine and can
  be moved to its replacement.

Each is mounted at `/storage/<type>`, and the role creates the only two
directories below it:

```
/storage/<type>/data      live data - what a service reads and writes while it runs
/storage/<type>/backup    backup repositories - what a restore reads
```

The full layout, and what keeps two things from ever landing on one path, is in
[ARCHITECTURE.md](../../../../../../ARCHITECTURE.md).

Key behaviours:

- An existing filesystem is **never overwritten** (`force: false`), and an
  existing directory is never replaced, so applying the role to a machine whose
  storage already holds data is safe and idempotent.
- The mount is persistent: `ansible.posix.mount` with `state: mounted` writes the
  fstab entry and mounts it in one step.
- The role verifies the outcome before writing anything: it fails unless
  `/storage/<type>` really is a filesystem mounted from `storage_device` (the
  mount module alone reports ok when a foreign filesystem shadows the mount
  point). Creating `data/` and `backup/` under an absent mount would put them on
  the root disk, where the next successful mount shadows them and everything
  written to them goes with it.
- A `volume` must name its device. `local` may name one; without it the root is a
  directory on the machine's own disk.

## Facts

The role is the only place `/storage/<type>` is spelled. It sets:

| fact                 | value                      |
| -------------------- | -------------------------- |
| `storage_dir`        | `/storage/<type>`          |
| `storage_data_dir`   | `/storage/<type>/data`     |
| `storage_backup_dir` | `/storage/<type>/backup`   |

Every other role takes its paths finished, built from these - never by spelling
the mount point again.

See `meta/argument_specs.yml` for all variables.

## Example playbook

```yaml
- hosts: all
  roles:
    - role: blcks.cloud.storage
      vars:
        storage_type: volume
        storage_device: /dev/disk/by-id/scsi-0HC_Volume_123

- hosts: all
  tasks:
    - name: Deploy something that keeps state
      ansible.builtin.include_role:
        name: blcks.cloud.some_role
      vars:
        some_role_data_dir: "{{ storage_data_dir }}/some-role"
```
