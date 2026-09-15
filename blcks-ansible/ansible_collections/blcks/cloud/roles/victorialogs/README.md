# `victorialogs` role

Deploys [VictoriaLogs](https://docs.victoriametrics.com/victorialogs/) and
[VictoriaMetrics](https://docs.victoriametrics.com/) as podman quadlet containers,
with a [vmauth](https://docs.victoriametrics.com/victoriametrics/vmauth/) proxy in
front of both that turns `victorialogs_users` into accounts, and
[Caddy](https://caddyserver.com/) in front of vmauth terminating TLS. The log
storage lives in `<victorialogs_base_data_dir>/data` and the metric storage in
`<victorialogs_base_data_dir>/metrics`, which are expected to be on a mounted data
volume (see the [`storage`](../storage/README.md) role).

Key behaviours:

- **VictoriaLogs has no multi-user authentication.** It offers a single
  `-httpAuth.username`/`-httpAuth.password` pair, and its own documentation points
  at vmauth for anything more. That is why vmauth is part of this role rather than
  optional: each user is limited to the request paths it may reach (typically
  `/select/.*` for querying and `/insert/.*` for ingestion), and a request matching
  none of them is rejected instead of proxied.
- **The two stores share one proxy, and the path decides which answers.** A user's
  `paths` reach the log store and its `metrics_paths` the metric store, so one
  address and one account serve both: the controller reads a deployment's charts
  with `/api/v1/query_range` and its logs with `/select/.*`. VictoriaMetrics has no
  tenants of its own - multitenancy is a cluster feature - so what separates one
  tenant's series from another's is a label. For a machine's token that label is
  not a convention but a boundary: `extra_label` is applied to everything the
  request carries and overwrites whatever the machine put there, so a machine that
  relabels itself still writes into its own tenant.
- **From the network, caddy is the only way in.** It serves https on the
  VictoriaLogs port (`victorialogs_port`, 9428) and proxies to vmauth over the
  podman network; neither vmauth nor VictoriaLogs publishes a port any other host
  could reach (the loopback port below aside). So from any other host the
  certificate plus the user list is the entire access control, and the
  credentials never travel unencrypted - which is what lets the port face a
  public address, where the platform's own machines ship their logs from.
- **The certificate is issued for `victorialogs_tls_hostname`** by a public
  authority over the http challenge, so port 80 is published beside the TLS port
  and has to be reachable from the internet; the certificate and the account at
  the authority live under `<victorialogs_base_data_dir>/caddy`, on the data
  volume, so a rebuilt host does not run into the authority's rate limits. A host
  without a public name can set `victorialogs_tls_internal` and get a certificate
  from caddy's own CA, but every client then has to trust that CA.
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

## Tenants

VictoriaLogs files records per tenant, a pair of `AccountID`/`ProjectID` request
headers, and never answers across tenants. vmauth is where that is enforced:

- the platform's own writer (the controller host's caddy access logs) is a basic
  auth user whose `headers` pin it to the root tenant `0:0`;
- the machines a tenant's services run on write with tokens the controller mints,
  one per server, signed with the environment's key. The token's `vm_access` claim
  names the tenant and environment, and the jwt entry rewrites the tenant headers
  from it - a machine cannot reach root, or another tenant, by forging headers;
- the controller's reader passes the headers through and names the tenant it
  queries.

`victorialogs_jwt_public_keys` takes several keys so a replaced signing key and its
predecessor overlap. A token is revoked by dropping the key that signed it: vmauth
refuses a token without an expiry, so the controller sets one ten years out and
mints a fresh token on every deployment.

See `meta/argument_specs.yml` for all variables.

## Example playbook

```yaml
- hosts: logs
  roles:
    - role: blcks.cloud.storage
      vars:
        storage_volume_device: /dev/disk/by-id/scsi-0HC_Volume_123
        storage_volume_dir: /storage/volume
        storage_local_dir: /storage/local

    - role: blcks.cloud.victorialogs
      vars:
        victorialogs_base_data_dir: "{{ storage_volume_data_dir }}/victorialogs"
        victorialogs_listen_address: 0.0.0.0
        # what clients reach the store under, and what the certificate names
        victorialogs_tls_hostname: logs.example.com
        victorialogs_users:
          - username: controller
            password: "{{ victorialogs_search_password }}"
            paths: ["/select/.*"]
          - username: ingestion
            password: "{{ victorialogs_ingest_password }}"
            paths: ["/insert/.*"]
            # the platform's own writer, pinned to the root tenant
            headers: ["AccountID: 0", "ProjectID: 0"]
        victorialogs_jwt_public_keys:
          - "{{ machine_token_signing_public_key }}"
```
