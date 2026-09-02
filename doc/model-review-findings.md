# Data model findings

Open findings from the data model reviews of 2026-08-25 and 2026-09-02. The
schema integrity findings of both reviews are done: the tenant columns and their
composite keys, the unique resource ids, the deployment to service environment
key, and the undeploy guards. Remove an item when it is fixed.

## Bugs

None open.

## Scalability

None open.

## Code and rules do not agree

- **Permission scope is enforced only where a table is joined.**
  `createPermissionConditions` ignores the resource group and environment
  segments unless the repository passes those tables. Tenants, users, domains and
  connect devices pass none; servers pass the environment only; services,
  artifacts and takeouts pass the resource group only. So `srn:*:t1:*:env1:*`
  sees all users, domains, devices and services of tenant `t1`. By design where
  the entity has no resource group or environment, but the rule is written
  nowhere. Document it in doc/architecture/CODE.md, or apply the segments.
- **`secrets.service` is a scope no secret has.** Every `SecretType` is owned by an
  environment, a server, a provider or a service environment, and the glossary
  names those four. The column stays in `check_secrets_single_scope`, in both
  scope indexes, in `idx_secrets_service`, in `TenantPurgeRepository` and in
  `TenantServiceDeleteTest`. Drop it, or say why it stays.
- **Raw ids where a reference belongs.** `User.tenant` is a `TenantId`; every other
  entity carries a `TenantEntityReference`. `StatusEntity.entity` and
  `HealthEntity.entity` are bare `UUID`s; use `AnyEntityId`.
- **`create(name: String)` on the named repositories.** doc/architecture/CODE.md says a
  repository takes `<Entity>Name`; they take `String` and validate again.
- **`ArtifactType.retainsHistory` is not applied.** The doc says a type that
  does not retain history keeps only the newest generation; `ArtifactsRepository
  .create` never deletes one. The only type sets it to `true`. Also, nothing
  prunes `service_configurations` although the changelog describes a pruning
  chain.
- **`ServerTypeEntity.provider` nests a full `ProviderEntity`**, not a reference.
- **A deployment has two names.** `DeploymentEntity.logText()` says
  `deployment of web/prod`, `DeploymentEntityReference.logText()` says
  `deployment (<rid>)`. Every other entity and its reference say the same thing.
- **`ServerEntity` is the unassigned leaf**, not "the server entity".
  `UnassignedServerEntity` says what it is, and `EnvironmentServersRepository
  .create` loses its cast.
- **`deployments.deleted` is written by tests only.** The reconcile toward absent
  that sets it (ADR 0001, step 3) is not built yet, so an undeploy is requested and
  never completes. The ADR records this in its status line.

## Dead code and small items

- `ModelConstants.tenantResourceId`, `environmentResourceId` and
  `deploymentResourceId` have no callers. The last two return a `String` under
  a name that reads as a typed resource id.
- `tenants.updated` and `resource_groups.updated` are never written.
- `ansible_events` resource id columns are `varchar(64)`; every other one is
  `varchar(12)`.
- `ServicesRepository.update` with `configuration = null` sets `updated` for
  no change.
- `ServiceEnvironmentsRepository.create` reads, then inserts. Two first deployments
  of one pair racing end in a unique violation on
  `idx_service_environments_service_environment` rather than in `onConflict`.
  Harmless inside the deploy transaction, which holds the service open.
