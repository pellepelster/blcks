# API security findings

Open findings for the security review of the REST API. The review was a static read of
`blcks-controller` on 2026-09-22: the security layer, all 22 controllers, each `blcks-model`
repository they call, and the deployed network layout. Nothing was run, and the Keycloak realm was
not part of the review.

## Result

No path was found that lets a tenant read or write the data of another tenant.

- **Token to tenant.** `SolidblocksJwtAuthenticationConverter` requires `sub`, `email` and one
  tenant across all `groups`. `PrincipalTenantCache.resolve` then requires that the tenant exists
  here and that the local user row of `sub` belongs to it. A token whose Keycloak group was changed
  is denied. The decoder validates the issuer, `azp`/`aud` and `typ=Bearer`, so ID and refresh
  tokens are refused.
- **srn grammar.** `EntityName.VALID_NAME` refuses `*` and `:`, so no tenant name can mint
  `srn:*:*:*:*:*`.
- **Repository scoping.** Every `get`, `list` and `page` of services, deployments, environments,
  servers, artifacts, takeouts, domains, connect devices, service environments and the activity log
  applies `createPermissionConditions` joined to `tenants.name`. An empty permission set gives
  `false`, not everything.
- **References between entities.** `POST /deployments` (service, environment, server type), the
  java-spring `links` and `artifact`, the pages `domains` and `environment`, takeouts,
  `rotate-secrets` and connect resolve each referenced id in the scope of the caller. A manager's
  `validateOnUpdate` derives `tenantPermissions(existing.resourceGroup.tenant.name)` from a service
  the caller already resolved, so it cannot widen the scope.
- **Machine and admin tokens.** Each filter authenticates only its own paths, and the `hasRole`
  rules name the same paths. Tokens are compared in constant time. An ansible event is held against
  `DeploymentInstanceCache.runsOn(deployment, server)`, so a compromised server cannot forge the run
  result of another deployment.
- **Query injection.** The log `search` term is quoted before it reaches LogsQL, and the query runs
  under the VictoriaLogs account of the tenant. The metrics queries take no user text.
- **Downloads.** `Content-Disposition` is encoded, so a file name chosen by an uploader cannot add a
  header.
- **Public endpoints.** `POST /register` answers the same 201 for a new and for a known email;
  `POST /register/resend` always answers 202. Both are rate limited per address, per email and in
  total. The address comes from Tomcat's `RemoteIpValve`, which reads a forwarded address only from
  a private-range peer, and the deployed controller is reachable only from caddy over the container
  network (`environments/modules/ansible/site.yml`).

## Needs a fix

No open finding.

## Fixed

- **S1 - A domain is registered and routed without proof of ownership.** `POST /domains` accepted
  each FQDN that is not below the root domain and made it unique across all tenants.
  `PagesService.validateOnUpdate` checked that the domain belongs to the tenant, but not that the
  tenant controls the name. `DnsValidator` served only the informational `GET /domains/{id}/verify`.
  Effects: a tenant could register a domain that another tenant owns, and the owner got
  `NAME_TAKEN` until the first tenant deleted it. If the owner already pointed the DNS at the
  platform, the page of the first tenant was served on that host, and caddy got a certificate for
  it. `NAME_TAKEN` also told a caller which domains exist on the platform.
  **Fix:** a domain is `pending` from its create and `verified` once `POST /domains/{id}/verify`
  finds the domain's verification record, a TXT record on `_blcks-verification.<domain>` that
  carries a token blcks drew for that domain (`DomainVerification`). The address records were
  not used as the proof, because the owner may point the name here before another tenant
  registers it; only the zone's owner can publish the TXT record. A name is verified for one
  tenant at most (`idx_domains_name_verified`), a pending row blocks nobody, `PagesService`
  refuses a pending domain with `DOMAIN_NOT_VERIFIED`, and `CaddyProxyManager` routes verified
  domains only. `NAME_TAKEN` now names only verified domains, which are public through the
  page served on them. The platform admin marks a domain verified without the record through
  `POST /admin/tenants/{tenant}/domains/{domain}/verify`, for the rows from before the fix.

## Accepted

- **S2 - `POST /register` names the tenants that exist.** The 400 `NAME_TAKEN` tells a caller that
  the name is in use. The code accepts this, because the name is public in the host names of the
  tenant, and the endpoint is rate limited. Recorded so that the decision is explicit.

## Robustness

- **S3 - `GET /admin/servers/{name}/ssh` can be ambiguous.** A server name is unique in its tenant
  or environment, not across them. `singleByName` throws for a name two tenants share, and the
  endpoint answers 500. It is admin only and fails closed, so it is not a bypass.
  **Fix:** let the admin CLI ask for the server by resource id.
- **S4 - The membership of a user is cached for five minutes.** `PrincipalTenantCache` keeps a
  resolved `sub` to tenant answer for five minutes. Today the only removal of a user is the wipe of
  the tenant, which calls `forget()`. If a removal of one user from a tenant is added later, that
  path has to call `forget()` too, or the user keeps access until the cache expires.
