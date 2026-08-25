# Data model findings

Open findings from the data model review of 2026-08-25. The schema integrity
findings of that review are done (changeset `tenant-integrity`). Remove an item
when it is fixed.

## Bugs

- **Tenant purge does not remove environment servers.**
  `TenantPurgeRepository.purge` collects servers with `servers.tenant = <tenant>`.
  An environment server has `tenant = NULL` (see
  `chk_servers_tenant_xor_environment`), so it stays, and the delete of
  `environments` fails on `fk_servers_environment`. `TakeoutsRepositoryTest`
  ("purging a tenant removes its takeouts") avoids `serviceFixture()` because of
  this. Fix: collect `servers.tenant = <tenant> OR servers.environment IN
  (<environments>)`, and purge their secrets and status/health rows too.
- **No lock between service delete and deployment create.**
  `ServicesRepository.markDeleted` reads "no active deployment" and
  `DeploymentsRepository.create` reads "service not deleted". Both are
  read-then-write without a row lock, so two concurrent calls can leave an
  active deployment on a deleted service. Fix: `SELECT ... FOR UPDATE` on the
  services row in both, the same lock `allocateVersion` uses.

## Scalability

- **Every list query ranks the whole status and health tables.**
  `TimelineRepository.latestPerEntity` is a window function over all of
  `entity_status` / `entity_health`, and every `list()` LEFT JOINs it. Postgres
  cannot push the outer join key into the window subquery, so each list is a
  full scan. `entity_status` is wiped at start; `entity_health` is never pruned
  and grows without limit. Options: a retention sweep for `entity_health`; a
  `LATERAL (... ORDER BY timestamp DESC, id DESC LIMIT 1)` join that uses the
  index per row; or a current-value table kept on insert, with the timeline for
  history.

## Code and rules do not agree

- **Permission scope is enforced only where a table is joined.**
  `createPermissionConditions` ignores the resource group and environment
  segments unless the repository passes those tables. Tenants, users, domains,
  services and artifacts do not (or only partly), so `srn:*:t1:*:env1:*` sees
  all users, domains and services of tenant `t1`. Document this in
  ARCHITECTURE.md, or apply the segments.
- **Raw ids where a reference belongs.** `DomainEntity.tenant` / `service` and
  `User.tenant` are `TenantId` / `ServiceId`; every other entity carries a
  `TenantEntityReference`, and the domains query already joins `tenants`.
  `StatusEntity.entity` and `HealthEntity.entity` are bare `UUID`s; use
  `AnyEntityId`.
- **`create(name: String)` on the named repositories.** ARCHITECTURE.md says a
  repository takes `<Entity>Name`; they take `String` and validate again.
- **`ArtifactType.retainsHistory` is not applied.** The doc says a type that
  does not retain history keeps only the newest generation; `ArtifactsRepository
  .create` never deletes one. The only type sets it to `true`. Also, nothing
  prunes `service_configurations` although the changelog describes a pruning
  chain.
- **`ServerTypeEntity.provider` nests a full `ProviderEntity`**, not a reference.
- **`DeploymentEntity.logText()`** renders nested quotes
  (`deployment of 'service 'web'/environment 'prod''`) and differs from
  `DeploymentEntityReference.logText()` (`deployment (<rid>)`).
- **`ServerEntity` is the unassigned leaf**, not "the server entity".
  `UnassignedServerEntity` says what it is, and `EnvironmentServersRepository
  .create` loses its cast.

## Dead code and small items

- `ModelConstants.tenantResourceId`, `environmentResourceId` and
  `deploymentResourceId` have no callers. The last two return a `String` under
  a name that reads as a typed resource id.
- `tenants.updated` and `resource_groups.updated` are never written.
- `ansible_events` rows stay after a tenant purge. Their resource id columns are
  `varchar(64)`; every other one is `varchar(12)`.
- `ServicesRepository.update` with `configuration = null` sets `updated` for
  no change.
- `TakeoutEntity` implements `HasEntityStatus`, but its status is a column of
  its own and nothing writes `entity_status` for it.
- A domain's activity log is always empty: `expand()` files a `DomainEntity`
  under its tenant and `activity_log` has no domain column. `ArtifactEntity`
  and `TakeoutEntity` are not in `expand()` and throw when logged directly.
