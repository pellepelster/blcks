# ADR 0001: A deployment is deleted by reconciliation

Status: accepted, 2026-09-02. The columns, the request and the console are in place; the
reconcile toward absent is not built yet.

## Context

A deployment is never deleted today. A redeploy supersedes it, and the superseded deployment
stays as history. A tenant cannot remove a service from an environment; the only way out is the
wipe of the whole tenant.

Deleting a deployment is a process at the provider: the run that removes the service from its
machine, the DNS records, the proxy routes. Each step can fail. A model that records only "deleted"
cannot show a deletion that still runs, or one that failed.

The status of an entity lives in `entity_status`, and the controller empties that table at every
start (`EntityStatusRepository.cleanupEphemeralData`). A deletion that lives only in a status is
forgotten by a restart. The `takeouts.pending` column exists for this reason: the fact that must
survive a restart is a column of the entity's own table, and the status holds only the progress.

The deployment jobs already reconcile. `DeploymentDiffJob` compares the resource group of a
deployment with what the provider has, and `DeploymentApplyJob` makes the difference. A failure
sets the status `error` and writes the activity log; the next tick tries again.

A server holds more than one deployment over time, and has a reconcile loop of its own
(`ServerDiffJob`, `ServerApplyJob`) whose purpose is to make the machine exist. The resource group
of a server (`server-<id>`) is separate from the resource group of a deployment
(`deployment-<id>`), see `ModelConstants.resourceGroupName`.

The provisioner destroys a resource only to re-create it (`Provisioner.apply`). There is no
operation that destroys a resource group as a whole; `ProvisionersRegistry.destroy` destroys one
resource.

## Decision

1. **Two columns on `deployments`.** `deletion_requested timestamptz` records that a tenant asked
   for the deletion, and `deleted timestamptz` that it is complete. A check constraint holds
   `deleted IS NULL OR deletion_requested IS NOT NULL`. A deployment with both columns null is a
   normal one. The columns are timestamps, not booleans: they say when, and they match
   `services.deleted`, `secrets.retired` and `takeouts.finished`.

2. **The action is _undeploy_, and only the active deployment is a candidate.** A superseded
   deployment holds no resources; the newer one owns them. `DELETE /api/v1/deployments/{id}` sets
   `deletion_requested` and writes the activity log. It refuses, with an error that says why, while:
   - a takeout of the deployment is pending or running - the export reads the data the destroy
     would remove;
   - a configuration version of another service links to the deployment's service - that service
     was configured with what the deployment provides. This is the rule a service delete applies
     (`ServiceDeleteResult.Linked`), and the same check answers it.

3. **The deployment's own jobs reconcile toward absent.** When `deletion_requested` is set, the
   diff job compares the resources of the deployment's group with the provider and the apply job
   destroys every one of them, in reverse dependency order, through a new
   `Provisioner.destroy(resourceGroups)` beside `apply`. The status runs `pending`, `working`,
   `idle` as for a rollout. A failure sets `error` and writes why to the activity log, and the next
   tick tries again. When every resource is gone, the job sets `deleted`, removes the deployment's
   jobs, and the deployment is history.

4. **The server stays.** A deployment destroys the resources of its own group and nothing of the
   server's. A server whose deployments are all deleted is reclaimed by the server's reconcile
   loop, which is the subject of a record of its own. This record only fixes the boundary between
   the two groups.

5. **Active means not superseded and not deleted.** The partial unique indexes
   `idx_deployments_service_environment_active` and `idx_deployments_server_active`, the
   repository's `listActive`, and the console's notion of the active deployment all read
   `superseded_by IS NULL AND deleted IS NULL`. The two columns are independent: a deleted
   deployment is not superseded, and a superseded one is never deleted. Once `deleted` is set, the
   service can be deployed into the environment again, as a first deployment.

6. **The live data goes with the deployment.** The deployment's data directory on the machine
   (`ModelConstants.deploymentDataDir`) is one of the resources the destroy removes. Backups below
   the backup root stay until the server goes. A takeout before the undeploy is how a tenant keeps
   the data.

7. **The console shows a deletion as work.** A deployment with `deletion_requested` set and
   `deleted` null reads "deleting", in the tone of its status: amber while pending, yellow while the
   destroy runs, red when it failed. A deleted deployment is listed as history, like a superseded
   one.

## Consequences

- One loop and one status vocabulary cover rollout and removal. A retry after a failure, and the
  resumption after a restart, come from the loop as it is: `deletion_requested` survives the boot
  that empties the status, and the next diff continues the deletion.
- The provisioner gains `destroy(resourceGroups)`, and every resource provisioner must destroy
  what it applies. For the resources an ansible role applies this is a run of the role with the
  service absent, which the roles do not have today. This is most of the work.
- A destroy must be idempotent: it looks a resource up before it destroys it, as `apply` does,
  because a restart can repeat a run that was half done.
- The frontend rule that a status colour says whether work is going on holds unchanged; a deletion
  is work.
- The tenant purge is not affected: a deleted deployment is a row of the tenant like any other.
- Glossary: _undeploy_ and _deleted deployment_ are canonical terms.

## Alternatives considered

- **Statuses `deleting` and `deleted` in `entity_status` only.** Lost at every restart. The intent
  must be a column of the deployment.
- **A `deployment_deletions` work-queue table, like `takeouts`.** It records every attempt, but it
  is a second reconciler for a desired state the first one already expresses, and its `error`
  column repeats what the activity log holds. A takeout has an `error` column because a failure is
  its final outcome; a deletion is retried until it holds.
- **A boolean `mark_for_deletion`.** A timestamp is the boolean and the time; the schema records
  every other such fact as a timestamp.
- **A hard delete of the row.** It loses the history and the ansible events keyed by the resource
  id, and takeouts reference deployments, so their rows and archives would have to go too.
- **Destroying the server with its last deployment.** A server holds more than one deployment over
  time, and its own loop re-creates the machine unless it is stopped first. The lifecycle of a
  server belongs to the server's loop.
