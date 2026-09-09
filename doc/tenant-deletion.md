# Tenant deletion

A proposal, not a decision. A tenant delete is immediate and admin only today.
This document records how a tenant gets the delete request that a deployment, a
server and an environment already have, and how a periodic job takes the tenant
apart before it wipes it.

The words are the ones in the [glossary](GLOSSARY.md): *delete request*, *delete
order*, *destroy job*. This proposal adds the tenant to all three.

## What exists today

**A delete request is two columns and a destroy job.** The row of a deployment,
a server and an environment carries `deletion_requested` and `deleted`, with a
check constraint that `deleted` implies `deletion_requested`
(`db.changelog-master.yaml`). The request stops the diff, apply and health check
jobs and starts a destroy job, which repeats until every resource it can remove
is gone and then calls `markDeleted`. `BaseEntityJob.isDeletionRequested` retires
a job whose entity moved on, and each service rebuilds the destroy job at start
for a row whose delete is requested and not complete
(`EnvironmentService.createJobs`).

**The delete order is held by refusals.** Each repository refuses a request that
would break it:

| Repository call | Refuses while |
|---|---|
| `DeploymentsRepository.requestDeletion` | a takeout is pending, or another service links to this one |
| `ServicesRepository.markDeleted` | the service has an active deployment, or another service links to it |
| `ServersRepository.requestDeletion` | a service is deployed on the server |
| `EnvironmentsRepository.requestDeletion` | the environment holds a server or a deployment |
| `DomainsRepository.delete` | a service serves the domain |

**A tenant has none of this.** `tenants` has no deletion columns.
`TenantService.delete` is a wipe: it asks every `TenantDataManager` to remove
what it stores (keycloak group and members, the tenant's storage directory),
then `TenantPurgeRepository.purge` deletes the whole row graph in one
transaction, then the quartz jobs go and the proxy reconciles. It runs
synchronously inside the admin request
(`AdminController.deleteTenant`, `blcks-admin tenant delete`). It never destroys
provisioned infrastructure: the machines, networks and buckets of the tenant stay
at the provider, and the rows that could find them again are gone.

That is the gap this proposal closes.

## The shape

1. A request records `tenants.deletion_requested` and hands the tenant to its
   destroy job.
2. The destroy job asks each family of tenant-owned entities to start its own
   delete, in delete order, and waits until the family reports that it is done.
   Each family already has the destroy job that does the work.
3. Once every family is done, the job runs the wipe that exists today: the data
   managers, then the purge.

The job is the only new piece of orchestration. Everything below the tenant keeps
its own invariants, its own destroy job and its own activity log.

## 1. Schema

Two columns on `tenants`, in the initial changeset, next to the ones on
`environments` and with the same comment and constraint:

```yaml
- column:
    name: deletion_requested
    type: timestamptz
    constraints:
      nullable: true
- column:
    name: deleted
    type: timestamptz
    constraints:
      nullable: true
```

```sql
ALTER TABLE tenants ADD CONSTRAINT check_tenants_deleted_requested
CHECK (deleted IS NULL OR deletion_requested IS NOT NULL)
```

`deleted` looks redundant, because the purge removes the row a moment later. It
is what makes a failed purge recoverable: it means *the data outside the database
is gone, the rows are not*. A destroy job that finds it set skips the data
managers and retries the purge alone. The unique index on `tenants.name` still
holds the name until the purge, so the name of a tenant that is being deleted
stays taken. `TenantService.validateAvailability` already refuses it.

## 2. Model

`TenantEntity` gets `deletionRequested: Instant?` and `deleted: Instant?`, with
the same documentation as `EnvironmentEntity`, and `isActive get() = deleted ==
null`.

`TenantsRepository` gets:

- `requestDeletion(id, permissions): TenantDeletionResult` with `NotFound`,
  `NotActive`, `AlreadyRequested` and `Requested`. A tenant refuses nothing on
  its own: everything below it goes with it, so there is no `HasServers` case.
- `markDeleted(id): Boolean`, which takes only a row with a request and no
  `deleted`, so a second run moves nothing.
- `listPendingDeletion(permissions)`, the rows with a request and no `deleted`,
  for the job rebuild at start.

## 3. `TenantDeletable`

One interface per family of tenant-owned entities, collected by Spring the way
`TenantDataManager` is. It sits next to it in
`blcks-core/.../core/tenant/`, and the entity services in the controller
implement it.

```kotlin
/**
 * One family of tenant-owned entities in the tenant delete. The tenant's destroy job asks each
 * family to start its delete, in [stage] order, and asks again on every run until [isDeleted].
 *
 * An implementation is idempotent: it records the delete request on every entity of the tenant
 * that has none, and does nothing for the rest. It does not wait for anything itself; the
 * family's own destroy jobs do the work, and the stage order keeps the delete order.
 */
interface TenantDeletable {
    /** What this family is called in the log, for example "deployments". */
    val what: String

    /** Delete order, leaves first. A family starts only after every lower stage is deleted. */
    val stage: Int

    /** Records the delete request on the entities of [tenant] that have none. Answers how many. */
    fun requestDeletion(tenant: TenantId): Int

    /** Whether every entity of this family in [tenant] is deleted. */
    fun isDeleted(tenant: TenantId): Boolean
}
```

The stages follow the refusal table above, leaves first:

| Stage | Family | Implemented by | `isDeleted` when |
|---|---|---|---|
| 10 | takeouts | `TakeoutService` | no takeout of the tenant is pending |
| 20 | deployments | `DeploymentService` | no active deployment is left |
| 30 | services | `ServiceService` | every service row is soft-deleted |
| 40 | servers | `ServerService` | every server is `deleted` |
| 50 | domains | `DomainService` | no domain row is left |
| 60 | environments | `EnvironmentService` | every environment is `deleted` |

Notes on the stages:

- **Takeouts go first** because a pending takeout refuses the undeploy. The
  stage waits for a takeout in flight; a takeout that a restart left pending is
  already reclaimed by `TakeoutService`. If waiting is not wanted, this stage
  cancels instead, which is a decision to take when the stage is written.
- **Deployments carry their machines.** `DeploymentService.markDeleted` already
  records the delete request on every machine the deployment leaves behind. The
  server stage is for the machines that no deployment owns.
- **Links protect nothing here.** `ServicesRepository.markDeleted` refuses a
  service another service links to, and `DeploymentsRepository.requestDeletion`
  does the same. In a tenant delete the linking service goes as well, so the
  refusal only makes the order undecidable. Each of the two repositories needs a
  tenant-wide entry point that drops the tenant's `service_links` rows first and
  then applies the delete request to the whole set. This is the one real piece of
  new repository work in the proposal.
- **Every stage is set-based.** `requestDeletion(tenant)` writes for the whole
  family in one transaction and then hands each entity to its destroy job, the
  way `ServerService.startDestroy` does for one machine.

### Why not a per-entity `Deletable`

A per-entity interface would give the job a list of entities to walk. It would
have to build that list across six repositories, and each family already knows
how to ask its own repository the set question ("are any active deployments
left?") in one query. The per-family interface also keeps the invariants, the job
handover and the activity log in the service that owns them.

## 4. `TenantDestroyJob`

A per-tenant entity job, like `EnvironmentDestroyJob`, scheduled at
`tenantsConfiguration.diffCheckInterval`.

- `TenantService.requestDeletion` records the request, logs `delete requested for
  account '<name>'` as a warning, stops the diff and health check jobs and calls
  `jobManager.createAndScheduleJobNow(tenant, TenantDestroyJob::class.java, ...)`.
  This mirrors `EnvironmentService.requestDeletion` line for line.
- `TenantService.createJobs` branches on `deletionRequested != null` and makes
  only the destroy job, so a restart picks a pending deletion up again.
- `isDeletionRequested(entity) = entity.deleted != null`, so the job retires
  itself once the wipe is through.

One run:

1. Walk the `TenantDeletable` beans sorted by `stage`. Take the first one whose
   `isDeleted` is false, call its `requestDeletion`, log what the tenant waits
   for, and end the run with `TenantStatus.working`. The next run picks up.
2. When every family reports `isDeleted`, run the wipe: the data managers, then
   `markDeleted`, then `TenantPurgeRepository.purge`, then the quartz cleanup and
   the proxy reconcile. This is `TenantService.delete` as it stands, split so the
   purge can be retried on its own when `deleted` is already set.
3. A run that throws leaves `TenantStatus.error` and the request in place. The
   next run repeats it. Nothing in the walk is destructive twice.

The job status uses the existing `TenantStatus` values: `working` while a stage
runs, `error` on a failed run. No new status value.

A single sweeper job over all pending tenants is the alternative. The per-tenant
job is proposed because it gets the entity lock, the activity log context, the
interrupt handling and the restart rebuild from `BaseEntityJob` for free, and
because every other destroy in blcks has this shape.

## 5. Who asks

- **Admin.** `DELETE /api/v1/admin/tenants/{name}` records the request and
  answers 202. `?force=true` keeps today's immediate wipe, which is what local
  cleanup and the integration tests want. `blcks-admin tenant delete` gets a
  `--force` flag and prints which of the two it did.
- **Console.** Out of scope here. The tenant-facing "delete this account" action
  calls `TenantService.requestDeletion` with the caller's permissions when it is
  built. It needs an owner-only check and a confirmation that asks for the
  account name.

## 6. While the delete runs

- **Jobs.** Only the destroy job of the tenant and the destroy jobs of its
  entities run. The stop is best effort, with `isDeletionRequested` as the
  backstop, as everywhere else.
- **API.** A tenant whose delete was requested must not take new work. The single
  choke point is `SolidblocksJwtAuthenticationConverter`, which builds the
  principal from the tenant: a tenant with a request gets no principal, so every
  request is refused. That also refuses the reads the console needs to show what
  is happening, so the friendlier variant is a read-only principal. Decide this
  when the console action is built; the admin path does not need it.
- **Registration.** The name stays taken until the purge, which
  `validateAvailability` already enforces.

## 7. Open gaps this touches

- **Log data is not deleted.** The tenant's logs live in VictoriaLogs under
  `tenants.logs_account_id`, and no `TenantDataManager` removes them. The purge
  drops the row that holds the account id, so nothing can find them afterwards.
  Either add a data manager for the log store, or record the retention as
  accepted. This is true of the wipe today; the proposal makes it easy to fix in
  one place.
- **No grace period.** The request starts the destroy at once. A retention window
  (`deletion_requested + n days` before the first stage runs) and a cancel while
  no stage has started are a later addition. Cancel is only safe before the first
  `requestDeletion` of stage 10; after that the entity deletes are not
  reversible.

## 8. Tests

- `TenantsRepositoryTest`: request, request twice, mark deleted, and the pending
  list.
- One test per `TenantDeletable`: `isDeleted` is false while one entity of the
  family is left, and `requestDeletion` is a no-op the second time.
- `TenantDestroyJobTest`: a tenant with a takeout, a deployment, a service, a
  server, a domain and two environments walks the stages in order, and the wipe
  runs once at the end. Assert the order, because the order is the point.
- `TenantPurgeRepositoryTest` already holds the table lists against the schema
  and needs no change.
- An integration test that provisions and then deletes a tenant is what proves
  the machines and networks are gone. `FullIntegrationTest` is the place.

## 9. Work order

1. Schema, `TenantEntity`, `TenantsRepository` and their tests.
2. `TenantDeletable` and the six implementations, with the tenant-wide link drop
   in `ServicesRepository` and `DeploymentsRepository`.
3. `TenantService.requestDeletion`, the split of `delete` into wipe steps, and
   `TenantDestroyJob` with the job rebuild at start.
4. Admin API and CLI, with `--force` for the immediate wipe.
5. Glossary: extend **delete request** and **delete order** with the tenant, and
   say that a tenant delete removes everything below it.
6. Later: the log store data manager, the console action with its API guard, and
   the grace period.
