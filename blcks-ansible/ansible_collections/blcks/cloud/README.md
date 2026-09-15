# blcks-ansible

The `blcks.cloud` Ansible collection for configuring blcks-managed hosts.

## Roles

- [`common`](roles/common/README.md) - base setup for Debian hosts; keeps the
  system up to date.
- [`sshd`](roles/sshd/README.md) - tightens the ssh daemon of a host with a
  drop-in: key-only logins, one named list of accounts, no forwarding it does
  not need, and sshd's own rate limit for a source that keeps failing.
- [`nftables`](roles/nftables/README.md) - filters what reaches a host: an
  input chain with a drop policy, beside the table podman writes.
- [`storage`](roles/storage/README.md) - mounts a block device as the host's
  storage volume; never overwrites an existing filesystem.
- [`docker_quadlet`](roles/docker_quadlet/README.md) - deploys container images
  as systemd services using podman quadlets.
- [`java_service`](roles/java_service/README.md) - runs a java application as a
  systemd service under its own user, and serves it on a domain with caddy.
- [`postgres_standalone`](roles/postgres_standalone/README.md) - standalone
  PostgreSQL instance from the PGDG apt repository, with optional encrypted
  pgBackRest backups to S3.
- [`restic_backup`](roles/restic_backup/README.md) - scheduled, encrypted
  restic file backups to S3, one job per application of the role; a job restores
  a backup path that holds nothing when it is applied, and a changed encryption
  password lands in a fresh repository via a password-hash segment in the
  repository path.
- [`vector_controller`](roles/vector_controller/README.md) - Vector as a quadlet
  container on the controller, shipping caddy's access logs to VictoriaLogs.
- [`vector_service`](roles/vector_service/README.md) - Vector installed natively
  on a service's machine, shipping the journal of the service's systemd units to
  VictoriaLogs.
- [`victorialogs`](roles/victorialogs/README.md) - VictoriaLogs as a quadlet
  container behind a vmauth proxy, with caddy terminating TLS in front.
- [`wireguard`](roles/wireguard/README.md) - runs a wireguard server on a
  machine, so the connect devices of its tenant reach what listens there; the
  peer list is written whole, so a device that is no longer in it is gone.
- [`role_markers`](roles/role_markers/README.md) - records which roles were
  applied to the machine, so a later diff asks the machine itself instead of a
  record kept beside it. Applied last, after every other role ran through.

## Plugins

- `http_notify` (callback) - posts play events to an HTTP endpoint, so a
  driving process can follow a run's progress.

## Requirements

The roles use three collections that are not part of `ansible-core`:
`ansible.posix` and `community.general` (the `storage` role), and
`community.postgresql` (the `postgres_standalone` role). `galaxy.yml` states them
as dependencies without a version. [`requirements.yml`](../../../requirements.yml)
pins the version of each one, and the controller image installs the collection set
from that file - see `blcks-controller/Dockerfile`, which also pins the
`ansible-core` the roles run on.

Add a new dependency to both files.

## Usage

Build and install the collection from this directory:

```sh
ansible-galaxy collection build
ansible-galaxy collection install blcks-cloud-*.tar.gz
```

Then reference its roles by their fully-qualified name:

```yaml
- hosts: all
  roles:
    - role: blcks.cloud.common
```
