# `vector_controller` role

Deploys [Vector](https://vector.dev/) as a podman quadlet container that follows
caddy's rolling json access logs and ships them to
[VictoriaLogs](https://docs.victoriametrics.com/victorialogs/) (see the
[`victorialogs`](../victorialogs/README.md) role).

Key behaviours:

- **VictoriaLogs has no Vector sink of its own.** It accepts the elasticsearch
  bulk protocol instead, so the sink is `elasticsearch` pointed at
  `<url>/insert/elasticsearch/`, with `_msg_field`, `_time_field` and
  `_stream_fields` passed as query parameters.
- **Rolled files are followed too.** The glob matches every `*.log` in the
  directory, because caddy renames the active file when it rolls and a glob
  matching only the active name would lose whatever had not been read yet. Vector
  identifies a file by its contents, so a renamed file keeps its checkpoint and is
  not shipped twice.
- **Checkpoints must outlive the container.** `vector_controller_data_dir` belongs on the
  data volume; without it a restarted shipper re-reads every access log caddy
  still keeps. `vector_controller_ignore_older_secs` bounds the damage if a checkpoint is
  lost anyway.
- **Back pressure instead of loss.** When the log server is unreachable Vector's
  buffer fills and it stops reading rather than dropping records; caddy's rolled
  files (100 MiB × 10, kept a week) hold them until it recovers. No disk buffer is
  configured because the log files already are one.
- **The user agent is lifted out as the plain field `user_agent`.** The header
  lookup is case-insensitive (clients and proxies vary the casing), and a request
  without the header carries no field. Underscored, so LogsQL needs no quoting
  around the field name. It stays a plain field on purpose: user agents are
  unbounded, and VictoriaLogs degrades when high cardinality values reach the
  stream fields.
- **Records are cleaned before they leave the host.** The remaining request and
  response headers are dropped - they carry cookies and authorization - for the
  same reason client addresses are masked and signing query parameters redacted
  where the log is written. Caddy's `msg` is the constant `handled request`, so a readable
  `<method> <host><uri> <status>` message is built in its place; everything else,
  including the fields caddy appends per route (`tenant_resource_id`,
  `service_resource_id`, …), is shipped unchanged and stays queryable.
- A line that is not caddy's json is dropped rather than shipped as noise.
- The account it ships with should only be able to reach the `/insert/` endpoints;
  the `victorialogs` role's user list is where that is enforced.
- Composes the [`docker_quadlet`](../docker_quadlet/README.md) role, inheriting its
  podman 4.4 requirement (Debian 13 or newer).

Only the access logs are shipped. The containers' own stdout goes to the host's
journal, and Vector's `journald` source needs the host's `journalctl` binary bind
mounted into the container to read it - brittle enough that it is deliberately
left out. A service's machine ships its journal through the
[`vector_service`](../vector_service/README.md) role instead, which installs
Vector natively for that reason.

See `meta/argument_specs.yml` for all variables.

## Example playbook

```yaml
- hosts: controller
  tasks:
    - name: Deploy the log shipper
      ansible.builtin.import_role:
        name: blcks.cloud.vector_controller
      vars:
        vector_controller_caddy_access_log_dir: /storage/volume/data/caddy/logs
        vector_controller_data_dir: /storage/volume/data/vector
        vector_controller_victorialogs_url: http://logs.internal.example.com:9428
        vector_controller_victorialogs_password: "{{ victorialogs_ingest_password }}"
```
