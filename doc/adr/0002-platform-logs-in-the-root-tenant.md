# ADR 0002 - The platform logs go into the root tenant, in streams of their own

- Status: accepted
- Date: 2026-09-23
- Related: [`vector_controller`](../../blcks-ansible/ansible_collections/blcks/cloud/roles/vector_controller/README.md),
  [`victorialogs`](../../blcks-ansible/ansible_collections/blcks/cloud/roles/victorialogs/README.md),
  [GLOSSARY.md](../architecture/GLOSSARY.md) (log store, logs tenant)

## Context

The log store keeps the records of the machines of the tenants and the caddy access logs of the
controller host. The controller wrote its own log only to the journal of its host. Thus the log was
lost when the journal rotated, and it was not possible to search it with the log of the machines.

The records of the controller must not go into the log of a tenant, and a query for a service must
not find them. The page metrics count the caddy records of a service with a stream filter, thus the
controller records must also stay out of these streams.

## Decision

1. The controller host ships the journal of `controller.service` to the log store. Vector runs as a
   native unit on the host, because the `journald` source runs the `journalctl` of the host.
2. The records go into the root logs tenant `0:0`, through the same account as the caddy access
   logs. vmauth pins that account to the root tenant. A service machine writes with a token that
   names its own tenant and cannot write into the root tenant.
3. The stream fields of a record from the journal are `scope=platform` and `component=<unit name
   without .service>`. The records have no tenant, environment or service id. Thus no stream filter
   for a service matches them.
4. The controller writes ECS json to stdout. A stack trace is one record, and the level is the plain
   field `level`.
5. A unit ships its journal only if it does not log PII. Keycloak is not shipped for this reason.

## Consequences

- The controller log stays for the retention period of the log store and is in its backup.
- Read it in the vmui with `_stream:{scope="platform",component="controller"}`. The console does
  not show it. A view in the console must be for the platform admin only, because the root tenant
  is not the data of a tenant.
- `podman logs controller` and `journalctl -u controller.service` show json lines.
- To ship one more platform unit, add it to `vector_controller_journal_units`. It gets a stream of
  its own.
