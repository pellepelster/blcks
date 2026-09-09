# Tenant deletion

How a tenant is removed, and why the removal is shaped this way. The words are
the ones in the [glossary](GLOSSARY.md): *delete request*, *delete order*,
*destroy job*, *tenant delete*, *wipe*.

## The two ways a tenant goes

**The delete request** is the normal one. It records
`tenants.deletion_requested` and hands the tenant to `TenantDestroyJob`. That job
takes the tenant apart, one family of entities at a time in the delete order, and
wipes the tenant once nothing is left. What the tenant provisioned is destroyed
at its providers on the way, because each entity is removed by its own destroy
job.

**The wipe on its own** is `TenantService.delete`, reachable as
`DELETE /api/v1/admin/tenants/{name}?force=true` and `blcks-admin tenant delete
--force`. It removes the data and the rows where the request is made and destroys
nothing at a provider, because the rows that could find those resources go with
it. It is for a tenant that has nothing running: a test, or a registration that
never got anywhere.

## The delete request

`TenantService.requestDeletion` records the request, writes the activity log
entry, stops the tenant's diff and health check jobs and schedules
`TenantDestroyJob` in their place. It refuses nothing: everything below the tenant
goes with the tenant, so the delete order is the destroy job's to keep, not the
schema's. Asking twice is not an error.

`tenants` carries the two columns every entity with a delete request has,
`deletion_requested` and `deleted`, with the check constraint that `deleted`
implies `deletion_requested`. `deleted` means *the data outside the database is
gone, the rows are not*: the purge that follows removes the row itself, so only a
wipe that failed between the two ever reads it.

## The families

`TenantDeletable` (in `blcks-core`, next to `TenantDataManager`) is one family of
tenant-owned entities. Spring collects the implementations, and `TenantDestroyJob`
walks them in `stage` order:

| Stage | Family | Implemented by |
|---|---|---|
| 10 | deployments | `DeploymentService` |
| 20 | services | `ServiceService` |
| 30 | servers | `ServerService` |
| 40 | domains | `DomainService` |
| 50 | environments | `EnvironmentService` |

`TenantDeletionStages` holds the numbers in one place, so the order can be read
without opening five files, and `TenantDeletionTest` holds the list against them.

Each implementation calls the same per-entity method a tenant asking for one
entity calls - `DeploymentService.requestDeletion(DeploymentId, …)`,
`ServiceService.delete`, `ServerService.requestDeletion`, `DomainService.delete`,
`EnvironmentService.requestDeletion` - so the activity log, the job handover and
the invariants are the ones that path already has. A refusal is not an error: the
entity is left for the next run of the destroy job.

Two points where the tenant delete differs from a tenant removing one entity:

- **Links protect nothing here.** `ServicesRepository.markDeleted` and
  `DeploymentsRepository.requestDeletion` refuse an entity another service links
  to, so that the linking service does not lose the target it reads its variables
  from. Every service of the tenant goes as well, so the refusal would only make
  the order undecidable, because two services can link to each other. Both take an
  `ignoreLinks` parameter, which only the tenant delete passes.
- **Takeouts have no stage.** A pending takeout refuses the undeploy of its
  deployment. The deployment stage leaves that deployment for its next run, so the
  export finishes or the takeout sweep reclaims it and the delete goes on by
  itself.

## The destroy job

`TenantDestroyJob` is a per-tenant entity job, scheduled at
`solidblocks.tenants.diff-check-interval`. `TenantService.createJobs` gives it to
every tenant with a delete request at start, in place of the diff and health check
jobs, so a restart picks a delete up again.

One run is `TenantService.advanceDeletion`: the first family that is not
`isDeleted` is asked to start, and the run ends. One family per run, because each
of them hands its entities to their own destroy jobs, which take minutes. When
every family is done the run wipes the tenant instead, and the purge takes the row
that the job runs on, which is what retires the job: `BaseEntityJob` deletes a job
whose entity is gone.

The job reports no status of its own. A tenant provisions nothing, so there is
nothing to diff and nothing to report; what the delete does is in the activity log
of the entities it removes.

## What the delete leaves

The environment's backup bucket. A backup is what a tenant wants back after
everything else is gone, so the bucket says
`BaseInfrastructureResource.preventDestroy` and the destroy of its environment
keeps it. The `AwsIamUser` that writes to it is not kept and goes first, because it
depends on the bucket, and the environment's own access key goes with its rows, so
nothing can write to the backups afterwards.

Nothing in blcks removes that bucket after the delete. Its lifetime belongs to
whoever runs the account: a lifecycle policy on the bucket, or a sweep over the
buckets whose environment is gone. The name is the environment's resource id, so a
retained bucket never stands in the way of a later tenant of the same name, and its
labels say whose it was.

`TenantDeleteIntegrationTest` holds this against a real AWS account:
`mise run dev:controller:test:integration:tenant-delete`.

## What is not covered

- **Log data stays.** The tenant's logs live in VictoriaLogs under
  `tenants.logs_account_id`, and no `TenantDataManager` removes them. The purge
  drops the row that holds the account id, so nothing can find them afterwards.
  Either add a data manager for the log store, or record the retention as
  accepted.
- **The API does not refuse a tenant that is going.** A tenant whose delete was
  requested can still be used until its entities are gone.
  `SolidblocksJwtAuthenticationConverter` is the one place that would refuse it,
  and refusing there also refuses the reads a console would need to show what is
  happening. The decision belongs with the console action.
- **There is no console action and no grace period.** The request is admin-only
  and starts the destroy at once. A retention window and a cancel are a later
  addition; a cancel is only safe before the first family starts, because the
  entity deletes are not reversible.
