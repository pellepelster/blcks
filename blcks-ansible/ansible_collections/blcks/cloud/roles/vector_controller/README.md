# `vector_controller` role

Installs [Vector](https://vector.dev/) natively on the controller host. Vector
ships two things to [VictoriaLogs](https://docs.victoriametrics.com/victorialogs/)
(see the [`victorialogs`](../victorialogs/README.md) role):

- caddy's rolling json access logs;
- the journal of the listed units of the host (`controller.service` by default).

Both go into the root tenant, through the `ingestion` account.

## Streams

The root tenant is the platform's. These rules keep its streams apart:

| Records | Stream fields |
|---|---|
| caddy access logs | `tenant_resource_id`, `environment_resource_id`, `service_resource_id`, `scope=platform` |
| journal of a unit | `scope=platform`, `component=<unit name without .service>` |

A journal record has no tenant, environment or service id. Thus a query for the
streams of a service, for example the page metrics, cannot match it. A service's
machine writes into the tenant of the service (see the
[`vector_service`](../vector_service/README.md) role). It cannot write into the
root tenant.

Query the controller's log in the vmui:

```text
_stream:{scope="platform",component="controller"} level:ERROR
```

## Key behaviours

- **Native, not a container.** The `journald` source runs the host's
  `journalctl`. A container would have to bind mount the binary and the
  libraries it links, and that breaks on the next host upgrade. The package
  comes from Vector's apt repository, pinned to the release that the
  `vector_service` role installs.
- **It runs as caddy's account.** Caddy writes its access log `0600`. A systemd
  drop-in (`vector.service.d/account.conf`) sets the unit to
  `vector_controller_uid` and adds the `systemd-journal` group, which gives
  access to the journal. Caddy's account exists only in its container, so the
  role creates it on the host as `vector_controller_account`.
- **A json log is read as json.** The controller writes ECS json to stdout. The
  human text becomes `message`, an `error.stack_trace` is added to it, and
  `log.level` and `log.logger` become the plain fields `level` and `logger`. A
  line that is not json, for example the output of the jvm before logging
  starts, is shipped as it is.
- **Two sinks, one account.** The stream key is a query parameter of the sink,
  so the journal has a sink of its own with `_stream_fields=scope,component`.
- **VictoriaLogs has no Vector sink of its own.** It accepts the elasticsearch
  bulk protocol, so the sinks are `elasticsearch` sinks that point at
  `<url>/insert/elasticsearch/`, with `_msg_field`, `_time_field` and
  `_stream_fields` as query parameters.
- **Rolled files are followed too.** The glob matches every `*.log` in the
  directory. Caddy renames the active file when it rolls, and a glob that
  matches only the active name loses the lines that Vector did not read yet.
- **The checkpoints must stay.** `vector_controller_data_dir` holds the file
  checkpoints and the journal cursor, so put it on the data volume.
  `vector_controller_ignore_older_secs` limits the damage if a checkpoint is lost.
- **Back pressure, not loss.** When the log server is unreachable, Vector stops
  reading. Caddy's rolled files (100 MiB × 10, kept a week) and the journal keep
  the records until the server is available again.
- **Access log records are cleaned on the host.** The request and response
  headers are removed, because they carry cookies and authorization. Caddy's
  `msg` is always `handled request`, so Vector writes
  `<method> <host><uri> <status>` as the message. All other fields, which
  include the fields that caddy adds for each route (`tenant_resource_id`,
  `service_resource_id`, …), are shipped as they are.
- **No PII.** The journal records stay 35 days in the store, and the store is
  backed up. Thus a unit that ships its journal must not log PII (see the
  root `CLAUDE.md`). For this reason, `keycloak.service` is not in the default
  list: keycloak can write login names into its log.
- The account that ships the logs must only get access to the `/insert/`
  endpoints. The user list of the `victorialogs` role enforces this.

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
        vector_controller_journal_units:
          - controller.service
```
