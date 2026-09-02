# ADR 0001: A deployment is deleted by reconciliation

Status: accepted, 2026-09-02. The columns, the request and the console are in place; the reconcile
toward absent is not built yet.

## Context

A deployment is never deleted today. A redeploy supersedes it, and a tenant who wants a service out
of an environment has only the wipe of the whole tenant.

Removing one is a process at the provider - the service on its machine, the DNS records, the proxy
routes - and every step can fail. So the model has to hold a removal that runs, and one that failed.
It cannot hold it in `entity_status`: the controller empties that table at every start. This is why
`takeouts.pending` exists - what must survive a restart is a column of the entity's own table, and
the status carries only the progress.

The deployment already has a loop that reconciles a desired state, retries a failure on the next
tick, and records both (`DeploymentDiffJob`, `DeploymentApplyJob`). Its resource group
(`deployment-<id>`) is separate from the server's (`server-<id>`), which the server's own loop owns.

## Decision

1. **Two columns on `deployments`**: `deletion_requested` when a tenant asked, `deleted` when it is
   done, with `CHECK (deleted IS NULL OR deletion_requested IS NOT NULL)`. Timestamps, like
   `services.deleted` and `takeouts.finished`: they are the boolean and the time.

2. **The action is _undeploy_, and only the active deployment is a candidate** - a superseded one
   holds no resources. `DELETE /api/v1/deployments/{id}` records the request and logs it. It
   refuses, each with its own error code, while a takeout of the deployment is pending or running
   (the export reads what the destroy would remove) and while another service's configuration
   version links to this deployment's service (that service was configured with it - the rule
   `ServiceDeleteResult.Linked` applies).

3. **The deployment's own jobs reconcile toward absent.** With `deletion_requested` set, the diff
   finds the resources of the deployment's group and the apply destroys them, through a new
   `Provisioner.destroy(resourceGroups)`. The status runs `pending`, `working`, `idle` as for a
   rollout; a failure is `error` plus an activity-log line, and the next tick retries. When every
   resource is gone the job sets `deleted` and removes the deployment's jobs.

4. **The server stays.** A deployment destroys its own group and nothing of the server's. A server
   whose deployments are all deleted is reclaimed by the server's loop - a record of its own.

5. **Active means not superseded and not deleted**, in the two partial unique indexes, in
   `listActive` and in the console. The columns are independent: a deleted deployment is not
   superseded, a superseded one is never deleted. Once `deleted` is set the service can be deployed
   into the environment again, as a first deployment.

6. **The live data goes with the deployment** (`ModelConstants.deploymentDataDir`); backups stay
   until the server goes. A takeout beforehand is how a tenant keeps it.

7. **The console shows a deletion as work**: "deleting" in the tone of the status, and a deleted
   deployment as history, like a superseded one.

## Consequences

- One loop and one status vocabulary cover rollout and removal. The retry and the resumption after
  a restart come from the loop as it is.
- The provisioner gains `destroy(resourceGroups)`, and every resource provisioner must destroy what
  it applies - for an ansible role, a run with the service absent, which the roles do not have.
  This is most of the work.
- A destroy looks a resource up first, as `apply` does: a restart can repeat a half-done run.
- The tenant purge is unaffected; _undeploy_ and _deleted deployment_ enter the glossary.

## Alternatives considered

- **`deleting` and `deleted` in `entity_status` only.** Lost at every restart.
- **A `deployment_deletions` work-queue table, like `takeouts`.** A second reconciler for a desired
  state the first one already expresses. A takeout has an `error` column because a failure is its
  final outcome; a deletion is retried until it holds.
- **A boolean `mark_for_deletion`.** A timestamp says the same and when.
- **A hard delete of the row.** It loses the history, and the takeouts and ansible events that name
  the deployment.
- **Destroying the server with its last deployment.** A server outlives one deployment, and its own
  loop re-creates the machine unless it is stopped first.
