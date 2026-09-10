# Data model findings

Open findings from the data model reviews of 2026-08-25 and 2026-09-02, checked
again on 2026-09-10 with a second pass over the schema from the database side.
The schema integrity findings of the first two reviews are done: the tenant
columns and their composite keys, the unique resource ids, the deployment to
service environment key, and the undeploy guards. The permission scope rule is
#223 and the cross-environment machine is #224. Remove an item when it is fixed.

## Bugs

None open.

## Scalability

- **`entity_health` grows without bound.** Health keeps a row per check by design
  (see `EntityStatusService.updateStatus`), the server check runs every 30 seconds
  per server, and only the tenant purge and the domain delete remove rows. That is
  about 2,900 rows per server per day. The same holds with a slower clock for
  `activity_log`, `ansible_events` and `server_syft_reports`: the cascade on
  `server_syft_reports.server` never fires because a server is soft-deleted. Add a
  retention sweep like `TakeoutsRepository.listExpirable`, or keep the newest N per
  entity.
- **Foreign key columns without a usable index.** `environments.tenant` has only the
  partial `idx_environments_tenant_name` and `(id, tenant)`; `service_environments
  .environment` is the second column of the pair key only, and `DeploymentsRepository`
  and `ServiceEnvironmentsRepository` look it up; `service_links.tenant` has none and
  the purge deletes by it. Small tables today, cheap to add now.

## Code and rules do not agree

- **`secrets.service` is a scope no secret has.** Every `SecretType` is owned by an
  environment, a server, a provider, a service environment or a placement slot.
  The column stays in `check_secrets_single_scope`, in both scope indexes, in
  `idx_secrets_service`, in `TenantPurgeRepository` and in `TenantServiceDeleteTest`.
  Drop it, or say why it stays. The glossary entry for **secret** names four owners
  and misses the placement slot; add it.
- **Raw ids where a reference belongs.** `User.tenant` is a `TenantId`; every other
  entity carries a `TenantEntityReference`. `StatusEntity.entity` and
  `HealthEntity.entity` are bare `UUID`s; use `AnyEntityId`.
- **`create(name: String)` on the named repositories.** doc/architecture/CODE.md says a
  repository takes `<Entity>Name`; they take `String` and validate again.
- **Nothing prunes `service_configurations`.** The changelog describes a reclamation
  chain over `fk_deployments_configuration` and `fk_services_current_configuration`,
  but no code deletes a version. The artifact half is done: `ArtifactService` prunes
  the older generations of a type that does not retain history.
- **`ServerTypeEntity.provider` nests a full `ProviderEntity`**, not a reference.
- **A deployment has two names.** `DeploymentEntity.logText()` says
  `deployment of web/prod`, `DeploymentEntityReference.logText()` says
  `deployment (<rid>)`. Every other entity and its reference say the same thing.
- **`ServerEntity` is the unassigned leaf**, not "the server entity".
  `UnassignedServerEntity` says what it is, and `EnvironmentServersRepository
  .create` loses its cast.

## Dead code and small items

- `resource_groups.updated` is never written; `ResourceGroupsRepository` has no
  update path at all.
- `ansible_events` resource id columns are `varchar(64)`; every other one is
  `varchar(12)`.
- `ServicesRepository.update` with `configuration = null` sets `updated` for
  no change.
- `ServiceEnvironmentsRepository.create` reads, then inserts. Two first deployments
  of one pair racing end in a unique violation on
  `idx_service_environments_service_environment` rather than in `onConflict`.
  Harmless inside the deploy transaction, which holds the service open.
- No check holds the counters to their range: `secrets.generation` and
  `artifacts.generation` start at 1, `services.version` and the slot and instance
  `index` at 0, `takeouts.finished` implies `started`. One line each.
- `servers.ip_address_v4`, `ip_address_v6` and `connect_devices.address` are
  `varchar`; `inet` validates and compares them.
- `deployments.superseded_by` is held to a deployment, not to one of the same pair.
  `DeploymentsRepository.create` sets it right; the schema would let a successor of
  another pair leave this one without an active deployment.
