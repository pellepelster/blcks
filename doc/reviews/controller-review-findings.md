# Controller findings

Open findings from the controller review of 2026-09-01, checked again against
the code on 2026-09-21. Five bugs of that review are fixed: the orphaned entity
jobs (PR #51), the service and server name validation (PR #52), the PostgreSQL
version fallback (PR #53), the range validator (PR #54), and the lock a long
apply lost, which `solidblocks.jobs.lock-duration` now sets.

Each finding has a number, which is unique in this file and does not change. A
finding that has a clear fix has a **Fix**. Remove an item when it is fixed, and
do not give its number to a different finding.

The check of 2026-09-21 removed four findings that are fixed:
`ServiceService.delete` now reads a `ServiceDeleteResult`, `createResourceGroup`
reads the configuration one time, `TakeoutsController.create` takes a `UUID`,
and only `BaseEntityJob` takes `EntityStatusService` from the application
context.

## Bugs

- **C1 - The controller writes secrets to the log.**
  `AnsibleEventsService.handle` logs the parsed event
  (`AnsibleEventsService.kt:39`), and the `msg` of a failed task holds free-form
  ansible output. This is against the "never log PII" rule in CLAUDE.md.
  **Fix:** log the type of the event and the keys of its metadata, but not the
  event.

## Scalability

- **C2 - Five recurring jobs do no work.** `ServiceDiffJob`, `TenantDiffJob` and
  `DomainDiffJob` always report `ok`. `TenantHealthCheckJob` and
  `ServiceHealthCheckJob` always report `healthy`. Each job runs every 30
  seconds for every entity, takes a lock, and writes a row. The environment
  health check is no longer part of this finding, because it now reads the
  backup bucket.
  **Fix:** write the constant value when the entity is created, and delete the
  five jobs. `entity_status` is durable, so the value has to be written once and
  not on every start.
- **C3 - The supersede of a deployment holds a request thread.**
  `DeploymentService.create` is `@Transactional` and calls
  `JobManager.stopAndDeleteAllJobsForEntity`, which waits for the runs in flight
  with `Thread.sleep`. The thread and its database connection are held for that
  time. The second half of this finding is fixed: `restoreJobsIfRolledBack`
  gives the superseded deployment its jobs back after a rollback. The wait is
  deliberate ("the caller needs the answer now"), so the fix needs a design
  decision: a shorter timeout for the request path, or an answer before the
  drain is complete.
- **C4 - Every authenticated request reads two rows.**
  `SolidblocksJwtAuthenticationConverter` resolves the tenant and the user for
  each request, and keeps no cache.
  **Fix:** keep the resolved pair in a cache with a short lifetime, with the
  subject and the tenant name as the key. Remove the entry when the user or the
  tenant is deleted.

## Code and rules do not agree

- **C5 - The web layer sits in two package roots.** `SolidblocksApplication`
  scans `de.solidblocks.cloud.backend` and `de.solidblocks.cloud.controller`,
  because the move to `controller` is not finished. Deployments, servers,
  environments and domains are still under `backend`.
  **Fix:** move the four packages, then scan one root.
- **C6 - The jobs take their collaborators three ways**: as constructor
  parameters, as `applicationContext.getBean(...)` in the base class, and as
  `applicationContext.getBean(...)` for each call, for example in
  `EnvironmentHealthCheckJob.healthCheck`. There are 27 `getBean` calls. The
  second half of this finding is fixed: the diff jobs and the apply jobs now all
  carry `@Component`.
  **Fix:** Quartz builds the jobs through the Spring job factory, so give each
  job its collaborators as constructor parameters.
- **C7 - `JavaSpringService` names `PostgresqlStandaloneService.TYPE`** as the
  only target type a link can have (`JavaSpringService.kt:184`). The registry
  knows which types offer link variable groups.
  **Fix:** ask the registry for the types that offer link variable groups.
- **C8 - The admin endpoints take types unchecked.**
  `AdminController.createProvider` takes any `type`, and
  `ProviderService.create` validates only the name and the description. A server
  type whose name is not a `HetznerServerType` is accepted, and fails first in
  the apply job (`HetznerServerResourcesFactory.kt:58`).
  **Fix:** refuse a provider type that no server resources factory is
  registered for. Let that factory validate the name of a server type when the
  server type is created.

## Dead code and small items

Nothing in `src/main` calls these. Delete them, or give them their caller.

- **C9** - The `provisionersRegistry` bean in `ProvisionerConfiguration`.
  `ProvisionerFactory` builds its own registry for each run.
  **Fix:** delete the bean.
- **C10** - The buffered mode of `ActivityLogContext` (`flush`, `discard`), the
  taint path of `Provisioner`, `Provisioner.diff(groups, taintCallback, log)`,
  `Provisioner.apply(diffs, log)` and `Provisioner.apply(resources)`. The diff
  job and the apply job call the overloads that use
  `ActivityLogContext.loggerOnly()`. The entity-backed mode is no longer part of
  this finding, because `BaseResourceGroupDestroyJob` now uses it. Either the
  diff job records its run through this context, instead of through
  `recordDiff`, or about 150 lines go.
- **C11** - `Provisioner.diff` fills `changedResources` and reads it nowhere
  (`Provisioner.kt:109`, `:137`).
  **Fix:** delete the list.
- **C12** - `ServiceManager.afterDeploy`. No manager implements it, and
  `DeploymentApplyJob.afterApply` reads the service and its configuration to
  call it.
  **Fix:** delete the hook and the read.
- **C13** - `ServerService.updateIpAddresses(ServerName, ...)`,
  `TakeoutService.list(deployment)`, and the two `valueOf` helpers of
  `ServiceFrontendConfiguration`.
  **Fix:** delete them.
- **C14** - `EnvironmentService.create` generates two certificate authorities
  for every environment. Only tests read them. The backup encryption key is no
  longer part of this finding, because `PostgresqlStandaloneService` now reads
  it.

## Duplication

- **C15** - `JobManager.afterCommitOrNow` and `PagesService.afterCommit` do the
  same thing.
  **Fix:** make one public helper, and call it from the two places.
- **C16** - `ServicesController.status` and `TenantsController.status`, and
  their two response types. Four response types repeat the same eight entity
  fields.
- **C17** - `ServiceFrontendConfiguration` declares `valueOf`, `validate`,
  `artifactOptions` and `pathOf` twice: once for the wizard, once for the
  editor. C13 removes the two `valueOf` helpers.

## Small items

- **C18** - `ServiceManagerRegistry` holds the frontend configuration of a type
  and the hooks the services call. The managers depend on the services, and the
  services depend on the registry. 22 constructor parameters carry `@Lazy` for
  that cycle. Two registries, one for each concern, remove most of them.
- **C19** - `PagesController` imports with a wildcard
  (`org.springframework.web.bind.annotation.*` and `java.util.*`).
  **Fix:** import each name.
- **C20** - `NumberConfigurationOption` has no `readonly` parameter. Every other
  simple option has one.
  **Fix:** add the parameter.
