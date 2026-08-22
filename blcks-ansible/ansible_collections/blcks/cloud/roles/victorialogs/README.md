# `victorialogs` role

Deploys [VictoriaLogs](https://docs.victoriametrics.com/victorialogs/) as a podman
quadlet container, with a [vmauth](https://docs.victoriametrics.com/victoriametrics/vmauth/)
proxy in front of it that turns `victorialogs_users` into accounts. The log storage
lives in `<victorialogs_base_data_dir>/data`, which is expected to be on a mounted
data volume (see the [`storage`](../storage/README.md) role).

Key behaviours:

- **VictoriaLogs has no multi-user authentication.** It offers a single
  `-httpAuth.username`/`-httpAuth.password` pair, and its own documentation points
  at vmauth for anything more. That is why vmauth is part of this role rather than
  optional: each user is limited to the request paths it may reach (typically
  `/select/.*` for querying and `/insert/.*` for ingestion), and a request matching
  none of them is rejected instead of proxied.
- **From the network, vmauth is the only way in.** The port VictoriaLogs itself
  publishes is bound to the loopback (see below), so from any other host
  `victorialogs_listen_address` plus the user list is the entire access control.
  Note that a Hetzner cloud firewall cannot help here - those filter the public
  interface only and never see private network traffic - so the bind address is
  what protects the port.
- Credentials travel as plain HTTP basic auth, so `victorialogs_listen_address`
  must be a private address. It defaults to the loopback for that reason.
- The images are **pinned to exact releases**: VictoriaLogs owns the on-disk format
  of its data directory, and a moved tag would swap the storage engine under
  existing data on the next run.
- Composes the [`docker_quadlet`](../docker_quadlet/README.md) role, so it inherits
  its podman 4.4 requirement (Debian 13 or newer). It also inherits that role's
  behaviour of never pruning units it no longer manages: renaming a container
  leaves the old unit and its running container behind.
- **The data is not backed up.** Unlike `postgres_standalone`, this role sets up no
  backup of any kind; retention (`victorialogs_retention_period`, optionally capped
  by `victorialogs_max_disk_usage`) is all that bounds the volume.

## Reaching the web UI

VictoriaLogs' own UI is not usable through vmauth: its users are scoped to the
`/select` and `/insert` paths, nothing maps `/`, and every asset request would need
credentials taken out of a terraform output. So the VictoriaLogs container also
publishes its port on `127.0.0.1:9429` (`victorialogs_loopback_port`), skipping
vmauth, and an ssh tunnel to the host is what gates it:

```shell
ssh -N -L 9429:127.0.0.1:9429 <logs host>
# then open http://localhost:9429/select/vmui/
```

That port carries **no authentication at all**, including the write and delete
endpoints. The loopback is what makes it safe, which is why the bind address is
hardcoded rather than exposed as a variable: only `victorialogs_loopback_port` can
be changed, never the address it binds to.

## Role variables

| Variable | Default | Description |
| --- | --- | --- |
| `victorialogs_base_data_dir` | _(required)_ | Base directory; the storage lives in `<base>/data`. Must be absolute. |
| `victorialogs_users` | _(required)_ | Accounts vmauth accepts; each entry has `username`, `password` and `paths`. |
| `victorialogs_image` | `docker.io/victoriametrics/victoria-logs:v1.52.0` | VictoriaLogs image. |
| `victorialogs_vmauth_image` | `docker.io/victoriametrics/vmauth:v1.149.0` | vmauth image. |
| `victorialogs_container_name` | `victorialogs` | Container name, and the name vmauth proxies to. |
| `victorialogs_vmauth_container_name` | `vmauth` | Container name and systemd unit name of the proxy. |
| `victorialogs_network` | `victorialogs` | Podman network both containers join. |
| `victorialogs_listen_address` | `127.0.0.1` | Host address vmauth is published on. |
| `victorialogs_port` | `9428` | Published port, and the port VictoriaLogs listens on internally. |
| `victorialogs_loopback_port` | `9429` | Host port VictoriaLogs is published on, on `127.0.0.1` only, bypassing vmauth. |
| `victorialogs_config_dir` | `/etc/victorialogs` | Where the generated vmauth configuration is written. |
| `victorialogs_retention_period` | `35d` | How long logs are kept. |
| `victorialogs_max_disk_usage` | `""` | Disk space cap (e.g. `25GB`); empty means uncapped. |
| `victorialogs_extra_args` | `[]` | Additional VictoriaLogs flags, appended verbatim. |

See `meta/argument_specs.yml` for the full specification.

## Example playbook

```yaml
- hosts: logs
  roles:
    - role: blcks.cloud.storage
      vars:
        storage_volume_device: /dev/disk/by-id/scsi-0HC_Volume_123
        storage_volume_dir: /storage/data

    - role: blcks.cloud.victorialogs
      vars:
        victorialogs_base_data_dir: /storage/data/victorialogs
        # the address the other hosts reach this one under, never a public one
        victorialogs_listen_address: 10.0.1.11
        victorialogs_users:
          - username: controller
            password: "{{ victorialogs_search_password }}"
            paths: ["/select/.*"]
          - username: ingestion
            password: "{{ victorialogs_ingest_password }}"
            paths: ["/insert/.*"]
```
