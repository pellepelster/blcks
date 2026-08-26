# `vector_service` role

Installs [Vector](https://vector.dev/) natively on a service's machine and ships
the journal of the service's systemd units to
[VictoriaLogs](https://docs.victoriametrics.com/victorialogs/) (see the
[`victorialogs`](../victorialogs/README.md) role). The controller's own logs are
shipped by the [`vector_controller`](../vector_controller/README.md) role.

Key behaviours:

- **Native, not a container.** Vector's `journald` source runs the host's
  `journalctl`; a container would have to bind mount the binary together with the
  libraries it links, which breaks on the next host upgrade. The package comes
  from Vector's apt repository, pinned to the same release the controller's
  container runs, so both speak the same configuration dialect.
- **Only the listed units are read.** `vector_service_units` names them in full
  (`<id>.service`); the rest of the journal is the machine's business, not the
  service's. The list may be a plain list or, from the Kotlin role wrapper, its
  JSON encoding.
- **Every record is labelled.** The tenant, environment, service, deployment and
  server resource ids are written into each record, and the entry is reduced to
  a fixed field set (`time`, `message`, `unit`, `priority`, `host` and the ids):
  a raw journal entry carries dozens of underscored fields that would only
  clutter the log ui.
- **A json log is read back as one.** With
  `vector_service_structured_logging`, a record's message is parsed as a document
  rather than shipped as a line: the human text becomes `message`, an
  `error.stack_trace` is appended to it, and `log.level` and `log.logger` become
  the `level` and `logger` fields. Best-effort on purpose - a jvm writes plain
  lines before its logging system takes over, and a message that is not json is
  shipped exactly as it arrived. `level` and `logger` are plain fields: putting
  either in the stream key would change the stream identity of every record.
- **One stream key with the controller.** `scope`, tenant, environment and
  service form the stream key here as they do for caddy's access logs, so a query
  by service id finds a service's logs wherever they were written. The
  deployment and server ids stay plain fields: a stream per deployment would
  multiply streams for nothing.
- **VictoriaLogs has no Vector sink of its own.** It accepts the elasticsearch
  bulk protocol instead, so the sink is `elasticsearch` pointed at
  `<url>/insert/elasticsearch/`, with `_msg_field`, `_time_field` and
  `_stream_fields` passed as query parameters.
- **The cursor outlives restarts.** Vector checkpoints the journal cursor in
  `vector_service_data_dir`, and reads entries from before the last boot too, so
  nothing is lost or shipped twice across a restart.
- **The machine writes with a token of its own.** The controller mints one per
  server, signed with the environment's key; the store's proxy verifies it and
  files every record under the tenant and environment the token names - the ids in
  the records are labels, the token is what isolates tenants. A compromised machine
  can write into its own tenant and nowhere else.

See `meta/argument_specs.yml` for all variables.

## Example playbook

```yaml
- hosts: service
  tasks:
    - name: Ship the service's logs
      ansible.builtin.import_role:
        name: blcks.cloud.vector_service
      vars:
        vector_service_units:
          - abc123def456.service
        vector_service_tenant_resource_id: t1r2e3s4o5u6
        vector_service_environment_resource_id: e1n2v3i4r5o6
        vector_service_service_resource_id: abc123def456
        vector_service_deployment_resource_id: d1e2p3l4o5y6
        vector_service_server_resource_id: s1e2r3v4e5r6
        vector_service_victorialogs_url: https://logs.example.com:9428
        vector_service_victorialogs_token: "{{ machine_write_token }}"
```
