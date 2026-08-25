# Per-machine JWT write access to VictoriaLogs

Status: implemented 2026-08-25, except the tenanted reads and the tenant wipe
(steps 6 and 7). Written 2026-08-24.

What the implementation departed from below:

- The ids are columns of the existing schema rather than a migration - no deployed
  system needed carrying over - assigned by a postgres sequence starting at 1.
- The signing key is a terraform `tls_private_key` handed to the controller as
  `VICTORIALOGS_SIGNING_KEY`, not a `SecretService` secret: the store's proxy needs
  the public half in its own config, so terraform is what holds both ends.
- Vector's elasticsearch sink speaks basic and aws auth only, so the token rides as
  an `Authorization` request header rather than through the sink's `auth`.
- vmauth refuses a placeholder inside a larger query argument, so the tenant cannot
  be stamped onto the records themselves as `extra_fields` - the tenant headers are
  the whole enforcement, and the `*_resource_id` fields stay machine-supplied labels
  that are only trustworthy within the machine's own tenant.

Verified against the dev environment on 2026-08-25 by
`JavaSpringServiceHetznerIntegrationTest`: a deployed machine's journal reaches
the store under the tenant its token names, and the root tenant holds none of it.
Two things that cost a round of debugging and are worth remembering:

- **vmauth rejects a token without `exp`** - 401, with no reason in the body or
  its log. The tokens expire ten years out, as the environment's certificate
  authorities do.
- The rewritten `AccountID`/`ProjectID` headers do replace what the client sent,
  which is what the isolation rests on.

## Goal

Every service machine ships its journal with a credential that can only write, and
only into its own tenant. Today all machines share the basic-auth `ingestion` user
and tenant isolation rests on the `tenant_resource_id` stream field, which vmauth
cannot enforce: a compromised machine can label its records with any tenant.

## Facts this rests on

- vmauth v1.149.0 is deployed (`roles/victorialogs/defaults/main.yml`). JWT users
  (>= 1.137.0), OIDC discovery (>= 1.138.0) and the `vm_access` claim with
  `{{.LogsAccountID}}` / `{{.LogsProjectID}}` placeholders (>= 1.147.0) are all
  open source, only mTLS routing and ip filters are enterprise.
  Docs: https://docs.victoriametrics.com/victoriametrics/vmauth/
- VictoriaLogs takes the tenant only from the `AccountID` / `ProjectID` request
  headers, both `uint32`, default `0:0`. There is no per-record tenant in a bulk
  body and no cross-tenant select. vmauth can enforce the tenant on writes only by
  injecting those headers.
- A blcks resource id (12 chars of `[a-z0-9]`, ~62 bits) cannot be mapped into a
  `uint32` without hashing, and a hash collision would silently merge two tenants'
  logs. The VictoriaLogs tenant therefore has to be a stored, sequence-assigned id.
- No VictoriaLogs-side config (vmauth, the controller host's Vector) may change
  when a tenant or environment is created. The controller's own writers are
  therefore not split per tenant.

## Layout

| Writer | Auth | VictoriaLogs tenant | Isolation by |
|---|---|---|---|
| Controller host, caddy access logs (`vector_controller`) | basic `ingestion`, unchanged | root `0:0` | stream field `tenant_resource_id`, as today |
| Service machines, journal (`vector_service`) | per-machine JWT | `logs_account_id:logs_project_id` from the token | vmauth header injection |
| Controller reads | basic read user | the tenant the query targets | controller sets the headers |

Root is the trusted multi-tenant bucket only the controller writes to. Two
invariants keep it safe: the `logs_account_id` sequence starts at 1, so no token
can carry `0`, and the JWT entry always injects the headers, so a machine cannot
reach root by omitting or forging them.

## Token

Minted by the controller per server, signed with ES256, no `exp` (machine-lifetime
credential; vmauth has no revocation, rotation is by replacing the key - the
`public_keys` list accepts several so old and new can overlap).

```json
{
  "iss": "blcks-controller",
  "sub": "<server resource id>",
  "scope": "logs:write",
  "iat": 1756000000,
  "vm_access": {
    "logs_account_id": 42,
    "logs_project_id": 7
  }
}
```

`logs_account_id` is the tenant, `logs_project_id` the environment, mirroring
VictoriaLogs' AccountID/ProjectID semantics.

Keycloak as the issuer was considered (`jwt.oidc.issuer`), but it would need a
client per machine plus a claim mapper; the controller already owns the machines
and their secrets. Switching later is a change to the vmauth entry only.

## vmauth config (static, `roles/victorialogs/templates/auth.yml.j2`)

```yaml
users:
  # controller's writer: pinned to root, cannot pick a tenant
  - username: ingestion
    password: ...
    url_map:
      - src_paths: ["/insert/.*"]
        url_prefix: "http://victorialogs:9428/"
        headers: ["AccountID: 0", "ProjectID: 0"]

  # machines: tenant from the token, overriding whatever the client sent
  - jwt:
      public_keys:
        - ...
      match_claims:
        scope: logs:write
    url_map:
      - src_paths: ["/insert/.*"]
        url_prefix: "http://victorialogs:9428/"
        headers: ["AccountID: {{.LogsAccountID}}", "ProjectID: {{.LogsProjectID}}"]

  # controller's reader: headers pass through, the controller chooses the tenant
  - username: controller
    password: ...
    url_map:
      - src_paths: ["/select/.*"]
        url_prefix: "http://victorialogs:9428/"
```

The `{{...}}` placeholders are vmauth's, so the Jinja template has to escape them.

## Implementation steps

1. Model: `tenants.logs_account_id` and `environments.logs_project_id`, one
   Liquibase changeset each, `uint32` range, unique, filled from a sequence
   starting at 1, set on create only like `resourceId`. Expose them on
   `TenantEntityReference` / `EnvironmentEntityReference` so anything holding a
   reference can address the tenant.
2. `blcks-victorialogs`: a `LogsTenant(accountId, projectId)` value with a `ROOT`
   constant; every `VictoriaLogsManager` call takes one and sends the two headers.
   `PageMetricsService` passes `ROOT` and keeps its stream filter, so page metrics
   do not change behaviour. This step can land on its own.
3. Signing key: one ES256 key pair generated on first start and stored through
   `SecretService` (pattern: `EnvironmentService` creating the ssh key and CAs).
   Public key exported the same way `victorialogs_ingest_password` is
   (`mise.toml`, terraform output) and passed to the `victorialogs` role.
4. Token minting in `JavaSpringService.vectorServiceRole(...)`: one token per
   server from the deployment's tenant and environment; `VectorServiceRole` carries
   the token instead of user/password. `vector_service` template switches the sink
   to `auth: { strategy: bearer, token: ... }`.
5. `victorialogs` role: replace the per-user `ingestion` entry with the three
   entries above; `victorialogs_users` shrinks to the read user. `VictoriaLogsProperties`
   loses `ingestUsername` / `ingestPassword` for machines (the controller host's
   `vector_controller` still uses them).
6. Reads of machine journals query the service's `LogsTenant`. A combined view of
   proxy and journal logs is two queries merged by time in the controller.
7. Tenant deletion (`deleteTenantData`): machine logs are one VictoriaLogs tenant,
   deletable by `AccountID` header on `/delete`; root-side caddy logs by stream
   filter as today.

## Verify before relying on it

- That a `headers:` entry in the vmauth `url_map` replaces a client-supplied
  `AccountID` header rather than appending to it. This is the security-critical
  line: test against the local stack by sending a forged header with a machine
  token and checking the records land in the token's tenant.
- That vmauth accepts an ES256 public key (docs say RSA/ECDSA, Ed25519 is not
  mentioned).

## Deliberately given up

A tenant's caddy access logs are not in the tenant's VictoriaLogs tenant. Handing
a tenant a raw read token would need vmauth's `logs_extra_stream_filters` on root
instead of a plain account id; the `tenant_resource_id` stream field is kept so
that stays possible.
