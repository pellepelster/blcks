# Controller findings

Open findings from the controller review of 2026-09-01. Four bugs of that
review are fixed: the orphaned entity jobs (PR #51), the service and server
name validation (PR #52), the PostgreSQL version fallback (PR #53), and the
range validator (PR #54). Remove an item when it is fixed.

## Bugs

- **The controller writes secrets to the log.** `AdminApiConfig` logs the
  generated admin token when the configuration holds none. `AnsibleEventsService
  .handle` logs the parsed event, and the `msg` of a failed task holds free-form
  ansible output. Both are against the "never log PII" rule in CLAUDE.md. Fix:
  log that the controller generated a token, but not the token. Log the type of
  the event and the keys of its metadata, but not the event.
- **A long apply loses its lock.** `Constants.defaultLockConfig` gives every job
  a `lockAtMostFor` of 7 minutes, and an ansible apply can take longer. The lock
  then expires while the run continues. The diff job of the same entity takes
  the lock and runs against the machine the apply still provisions. It no longer
  writes its own status over the `working` status of the apply, because
  `BaseResourceGroupDiffJob` does not run on that status (issue #136), but the
  diff still reads a machine that is half applied. Fix: make the value
  configurable, and set it above the longest apply. See
  [Multi-node scheduling](controller-scheduler-multi-node.md) for the value that
  more than one controller node needs.

## Scalability

- **Six recurring jobs do no work.** `ServiceDiffJob`, `TenantDiffJob` and
  `DomainDiffJob` always report `ok`. The tenant, the environment and the
  service health check always report `healthy`. Each job runs every 30 seconds
  for every entity, takes a lock, and writes a row. Fix: write the constant
  value when the entity is created, and delete the jobs. The status table is
  emptied at every start (`EntityStatusService.cleanupEphemeralData`), so the
  value must also be written when the controller starts.
- **`ServerService.resolveApiSecret` decrypts one secret per server per event.**
  An ansible run posts one event for each task. Each event reads every
  environment server and decrypts its `ServerApiSecret` until one matches. Fix:
  keep a hash of the secret in a column the lookup can use as a key, or hold the
  mapping in memory.
- **The supersede of a deployment holds a request thread.**
  `DeploymentService.create` is `@Transactional` and calls
  `stopAndDeleteAllJobsForEntity`, which waits up to 30 seconds with
  `Thread.sleep`. The thread and its database connection are held for that time.
  A rollback after the drain leaves the superseded deployment active, and
  without jobs until the next start.
- **Every authenticated request reads two rows.**
  `SolidblocksJwtAuthenticationConverter` resolves the tenant and the user for
  each request, and keeps no cache.
- **`CaddyProxyManager.pages()` grows with the estate.** It runs every 30
  seconds and reads the environments, the pages and the domains of each tenant,
  one tenant at a time.
- **The service list endpoints read and decrypt too much.**
  `PagesController.pageResponse` and `PostgresqlStandaloneController.response`
  read the deployments, the domains and the environments, and decrypt every
  stored password of one service. The `list` operations call them for every
  service of the tenant. A list of ten pages does that work ten times, and the
  response carries every password of every service in it.

## Code and rules do not agree

- **The web layer sits in two package roots.** `SolidblocksApplication` scans
  `de.solidblocks.cloud.backend` and `de.solidblocks.cloud.controller`, because
  the move to `controller` is not finished. Deployments, servers, environments
  and domains are still under `backend`.
- **The jobs take their collaborators three ways**: as constructor parameters,
  as `applicationContext.getBean(...)` in the base class, and as
  `applicationContext.getBean(...)` for each call in `credentials()`. The diff
  jobs carry `@Component` and the apply jobs do not, although Quartz builds both
  through the Spring job factory.
- **`ApiExceptionHandler` answers 400 for every `IllegalArgumentException`**,
  and puts its message in the response. A `require` in a library then reads as a
  validation error of the request.
- **`ServiceService.delete` reads a state out of a bare `IllegalStateException`**
  of the repository, and maps it to `SERVICE_DEPLOYED`.
- **`JavaSpringService` names `PostgresqlStandaloneService.TYPE`** as the only
  target type a link can have. The registry knows which types offer link
  variable groups.
- **The admin endpoints take names and types unchecked.**
  `AdminController.createProvider` takes any `type`. A server type whose name is
  not a `HetznerServerType` is accepted, and fails first in the apply job.

## Dead code and small items

Nothing in `src/main` calls these. Delete them, or give them their caller.

- `ProviderManager` and `ProviderManagerRegistry`. The interface is empty and
  has no implementation.
- The `provisionersRegistry` bean in `ProvisionerConfiguration`.
  `ProvisionerFactory` builds its own registry for each run.
- The entity-backed and buffered modes of `ActivityLogContext`, the taint path
  of `Provisioner`, `Provisioner.diff(groups, taintCallback, log)`,
  `Provisioner.apply(diffs, log)` and `Provisioner.apply(resources)`. The jobs
  call `ActivityLogContext.loggerOnly()` and a taint callback of `{ false }`.
  Either the diff job records its run through this context, instead of through
  `recordDiff`, or about 200 lines go.
- `Provisioner.diff` fills `changedResources` and reads it nowhere.
- `ServiceManager.afterDeploy`. No manager implements it, and
  `DeploymentApplyJob.afterApply` reads the service and its configuration to
  call it.
- `Constants.JOB_DATA_ACTIVITY_LOG_ID_KEY`,
  `ServerService.updateIpAddresses(ServerName, ...)`,
  `ActivityLogService.log(entity, message, messageFailure, messageSuccess,
  block)`, `TakeoutService.list(deployment)`, and the `valueOf` and `Typed`
  helpers of `ServiceFrontendConfiguration`.
- `EnvironmentService.create` generates two certificate authorities and a backup
  encryption key for every environment. Only tests read them.

## Duplication

- `JobManager.createAndScheduleJob` and `JobManager.createAndScheduleDiffJob`
  hold the same body under different type parameters.
- `JobManager.afterCommitOrNow` and `PagesService.reconcileAfterCommit` do the
  same thing.
- `ServicesController.status` and `TenantsController.status`, and their two
  response types. Four response types repeat the same eight entity fields.
- `ServiceFrontendConfiguration` declares `valueOf`, `validate`,
  `artifactOptions` and `pathOf` twice: once for the wizard, once for the
  editor.
- `JavaSpringService.createResourceGroup` reads the configuration twice, and
  `PostgresqlStandaloneService` reads it three times for one group.
- `BaseEntityJob` and `BaseEntityStatusJob` both take `EntityStatusService` from
  the application context.

## Small items

- `ServiceManagerRegistry` holds the frontend configuration of a type and the
  hooks the services call. The managers depend on the services, and the services
  depend on the registry. About 15 constructor parameters carry `@Lazy` for that
  cycle. Two registries, one for each concern, remove most of them.
- `PagesController` imports with a wildcard.
- `NumberConfigurationOption` has no `readonly` parameter. Every other simple
  option has one.
- `TakeoutsController.create` parses a UUID from a `String` field of the
  request. Every other endpoint takes a `UUID`.
