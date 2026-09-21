# Data model findings

Open findings from the data model reviews of 2026-08-25 and 2026-09-02, checked
again on 2026-09-10 with a second pass over the schema from the database side,
and checked against the code on 2026-09-21. The schema integrity findings of the
first two reviews are done: the tenant columns and their composite keys, the
unique resource ids, the deployment to service environment key, and the undeploy
guards. The permission scope rule is #223 and the cross-environment machine is
#224.

Each finding has a number, which is unique in this file and does not change. A
finding that has a clear fix has a **Fix**. Remove an item when it is fixed, and
do not give its number to a different finding.

The check of 2026-09-21 found all the findings still open. It changed the text
of M8, because the name of a deployment changed.

## Bugs

None open.

## Scalability

- **M1 - `entity_health` grows without bound.** Health keeps a row per check by
  design (see `EntityStatusService.updateStatus`), the server check runs every
  30 seconds per server, and only the tenant purge and the domain delete remove
  rows. That is about 2,900 rows per server per day. The same holds with a
  slower clock for `activity_log`, `ansible_events` and `server_syft_reports`:
  the cascade on `server_syft_reports.server` never fires because a server is
  soft-deleted.
  **Fix:** add a retention sweep like `TakeoutsRepository.listExpirable`, or
  keep the newest N rows for each entity.
- **M2 - Foreign key columns without a usable index.** `environments.tenant` has
  only the partial `idx_environments_tenant_name` and `(id, tenant)`;
  `service_environments.environment` is the second column of the pair key only,
  and `DeploymentsRepository` and `ServiceEnvironmentsRepository` look it up;
  `service_links.tenant` has none and the purge deletes by it.
  **Fix:** add one index for each of the three columns. The tables are small
  today, so the change is cheap now.

## Code and rules do not agree

- **M3 - `secrets.service` is a scope no secret has.** Every `SecretType` is
  owned by an environment, a server, a provider, a service environment or a
  placement slot. The column stays in `check_secrets_single_scope`, in both
  scope indexes, in `idx_secrets_service`, in `TenantPurgeRepository` and in
  `TenantServiceDeleteTest`.
  **Fix:** drop the column, the index and its part of the check, or say in the
  changelog why it stays.
- **M4 - Raw ids where a reference belongs.** `User.tenant` is a `TenantId`;
  every other entity carries a `TenantEntityReference`. `StatusEntity.entity`
  and `HealthEntity.entity` are bare `UUID`s.
  **Fix:** use `TenantEntityReference` and `AnyEntityId`.
- **M5 - `create(name: String)` on the named repositories.**
  doc/architecture/CODE.md says a repository takes `<Entity>Name`. The
  repositories of users, providers, servers, environment servers, tenants,
  server types, environments and domains take `String` and validate again.
  **Fix:** take the `<Entity>Name` class, and remove the second validation.
- **M6 - Nothing prunes `service_configurations`.** The changelog describes a
  reclamation chain over `fk_deployments_configuration` and
  `fk_services_current_configuration`, but no code deletes a version. The
  artifact half is done: `ArtifactService` prunes the older generations of a
  type that does not retain history.
- **M7 - `ServerTypeEntity.provider` nests a full `ProviderEntity`**, not a
  reference.
  **Fix:** add a `ProviderEntityReference`, and use it here.
- **M8 - A deployment has two names.** `DeploymentEntity.logText()` says
  `deployment of service 'web' in environment 'prod'`, and
  `DeploymentEntityReference.logText()` says `deployment (<rid>)`. Every other
  entity and its reference say the same thing. The reference holds only the id
  and the resource id, so it cannot say the first form without the two names.
- **M9 - `ServerEntity` is the unassigned leaf**, not "the server entity".
  **Fix:** rename it to `UnassignedServerEntity`, which says what it is. Then
  `EnvironmentServersRepository.create` loses its cast.

## Dead code and small items

- **M10** - `resource_groups.updated` is never written; `ResourceGroupsRepository`
  has no update path at all.
  **Fix:** drop the column.
- **M11** - `ansible_events` resource id columns are `varchar(64)`; every other
  one is `varchar(12)`.
  **Fix:** change the two columns to `varchar(12)`.
- **M12** - `ServicesRepository.update` with `configuration = null` sets
  `updated` for no change.
  **Fix:** return the entity and write nothing when the configuration is null.
- **M13** - `ServiceEnvironmentsRepository.create` reads, then inserts. Two
  first deployments of one pair racing end in a unique violation on
  `idx_service_environments_service_environment` rather than in `onConflict`.
  Harmless inside the deploy transaction, which holds the service open.
- **M14** - No check holds the counters to their range: `secrets.generation` and
  `artifacts.generation` start at 1, `services.version` and the slot and
  instance `index` at 0, `takeouts.finished` implies `started`.
  **Fix:** add one check constraint for each.
- **M15** - `servers.ip_address_v4`, `ip_address_v6` and
  `connect_devices.address` are `varchar`.
  **Fix:** change them to `inet`, which validates and compares them.
- **M16** - `deployments.superseded_by` is held to a deployment, not to one of
  the same pair. `DeploymentsRepository.create` sets it right; the schema would
  let a successor of another pair leave this one without an active deployment.
  **Fix:** make `fk_deployments_superseded_by` a composite key that includes the
  service environment.
