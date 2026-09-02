# ADR 0002: A service runs on several servers as one deployment with instances

Status: partly built, 2026-09-02. It replaces the one-server pin of a service/environment pair, and
it does not make a server hold more than one service.

The data model is in place: the two tables, the entities and their repositories, the wireguard
identity on the slot, and the machine name made from the role and the index. A pair fills one slot
and a deployment has one instance, so nothing behaves differently yet. `DeploymentEntity.server`
and `ServiceEnvironmentEntity.server` read that single one, which is what leaves the jobs, the
readers, the API and the console untouched.

Not built: decisions 4 to 8 and 10 to 11 - the instance as the reconciled entity, the run identity,
the slot-keyed job group, the status roll-up, the resource group per instance, the nominated slot,
and the choice of instance in connect. Those are what lifting the cardinality needs.

## Context

A service/environment pair runs on exactly one machine. The pair holds the machine in
`service_environments.server`, and the first deployment chooses it. Two partial unique indexes make
the rule: `idx_service_environments_server` gives a machine to one pair, and
`idx_deployments_server_active` gives a machine one active deployment.

Some services must run on more than one machine. A database has a primary and a replica. An
application has more than one application server.

Four properties of the model make this difficult.

The reconcile framework gives an entity one parent. `BaseEntityJob.parentEntity` returns a single
`ParentStatusReference`, and the job does not run while that parent is not ready
(`BaseEntityJob.kt:92-124`). A deployment on several machines has several parents, and the gate
cannot say this.

An ansible run is for one host. `Ansible.applyRoles` writes an inventory with one host, and
`AnsibleTarget` carries the secret of one machine for the event callbacks.

The identity of a run is the deployment. `AnsibleTarget` and `AnsibleRun` carry a
`DeploymentResourceId`, the ansible events are stored under it, the role markers on the machine use
it as their scope, and `AnsibleEventsService.lastRunSuccessful` reads the last run of it. With
several machines for one deployment, the events of all of them go into one history, and a run that
failed on one machine cannot be told from a run that failed on another.

The wireguard identity is scoped to the pair, not to the machine
(`SecretType.ServerWireguardPrivateKey`). The comment in `ServerService.createForDeployment` gives
the reason: a machine that replaces this one must answer with the identity that the devices already
trust. With several machines for one pair, all of them get the same identity, and a device cannot
tell which machine answered.

`ModelConstants.serverName` already makes a name from the tenant, the environment, the service, a
role and an index. The role and the index are always their defaults. The name shows the intention.

## Decision

1. **A rollout to several machines is one deployment with several instances.** It is not several
   deployments. `idx_deployments_service_environment_active` stays as it is: a pair has one active
   deployment. The supersede chain, the takeouts, the links and ADR 0001 stay as they are.

2. **A new table `service_environment_servers` holds the placement.** It has the pair, the server,
   a `role` and an `index`. It is unique on (`service_environment`, `role`, `index`) and unique on
   `server`. The column `service_environments.server` goes. The unique key on `server` keeps one
   pair for one machine, so this record does not make a machine hold two services.
   `ModelConstants.serverName` takes the role and the index of the slot, which is what its two
   unused parameters are for. The slot is what mints the name, because the machine is made for the
   slot and no deployment or instance exists yet at that moment.

3. **A new table `deployment_instances` holds the rollout on one machine.** It has the deployment,
   the server, the `role`, the `index`, a resource id and the tenant. It is unique on
   (`deployment`, `server`) and on (`deployment`, `role`, `index`). The column `deployments.server`
   goes, and `idx_deployments_server_active` becomes a partial unique index on the active instances
   of a server. The role and the index are copied from the slot the instance rolls out to. They say
   which machine of the service this is, and they are the same values that made the name of that
   machine. A reader of an instance does not have to go to the slot to know its part.

4. **The instance is the reconciled entity, not the deployment.** `DeploymentDiffJob`,
   `DeploymentApplyJob` and `DeploymentHealthCheckJob` move to the instance. The parent of an
   instance is its own server. The gate keeps one parent, so the framework does not change. This
   also avoids a change that a parent gate on the deployment would need:
   `DeploymentEntityReference` has no name and no status, and `asStatusParent` accepts neither.

5. **The instance resource id is the identity of a run.** `AnsibleTarget`, `AnsibleRun`, the
   `ansible_events` rows, the marker scope and `lastRunSuccessful` take the resource id of the
   instance in place of the resource id of the deployment. Each machine then has its own run
   history, and `PreviousRun` says what happened on that machine. This is the largest mechanical
   change of this record. The names on the machine, such as the units and the data directory, stay
   with the deployment, because one machine holds one instance of it.

6. **The jobs follow the placement slot.** Today they follow the pair, and a redeploy hands them
   over from the deployment it supersedes (`DeploymentService.kt:265-278`). `Constants.jobGroupName`
   must give an instance the group `tenant-environment-service-role-index`. Without this, the
   default branch gives each instance row its own group, and the guarantee that one diff job runs
   for one slot holds only while the drain succeeds. A redeploy drains every instance of the
   superseded deployment, all of them or none, and then makes the jobs of the new instances. The
   refusal while a run is in flight does not change.

7. **The deployment gets its status from its instances.** It is an error when an instance is an
   error, ready when all instances are ready, and pending otherwise. No entity does this today, so
   the roll-up is new work.

8. **`createResourceGroup` takes an instance.** The service manager then knows the role, and it can
   give a primary other roles than a replica. This is the point where a role becomes a difference on
   the machine.

9. **The wireguard key moves to the placement slot.** It is not scoped to the pair, and not to the
   machine. Each slot has its own identity, so each machine has its own. A machine that replaces the
   machine of a slot inherits the key of that slot, which keeps the property that the pair scope
   gave.

10. **A service manager nominates a slot for the callers that need one address.** A service link
    publishes one host (`linkVariableValues`), and a takeout runs on one machine. Both use the
    nominated slot, which for a database is the primary.

11. **Connect asks which instance.** It resolves a deployment and then needs one machine. It uses
    the same answer that it already gives when a service is in more than one environment: an error
    that lists the choices and asks for one.

## Consequences

- The base classes of the framework do not change. An instance is an ordinary reconciled entity: an
  id type, a resource id type, a status enum, a repository and the three jobs. `takeouts` is the
  pattern to copy. It is already a reconciled collection of rows under one deployment, with its own
  job, its own lock name and a partial unique index for "one at a time".
- An instance is the first reconciled child that applies a resource group of its own. A takeout runs
  no ansible. So the shape is known, but this use of it is new.
- The status roll-up is new. Nothing in the controller makes the status of an entity from the status
  of others, and `BaseEntityStatusJob` writes the status of the entity its job runs on. The roll-up
  must not flap, because `EntityStatusService.updateStatus` writes an activity-log line at every
  change.
- The new entity must be added to `ActivityLogExpand.expand`, which refuses an entity it does not
  know. An instance maps onto the columns that are there: the deployment and the server. It also
  needs a `logText`, which `LogTextTest` makes sure of.
- The schema is one changeset that is applied to an empty database and never migrated. So this is an
  edit of `db.changelog-master.yaml` and a jOOQ generation from `mise`, and not a migration.
- `ModelConstants.serverName` keeps its shape, but its role and index stop being defaults.
  `ServerService.createForDeployment` is the only caller that makes a machine, and it must take the
  role and the index of the slot it makes the machine for. Three test call sites also give the
  defaults today and must say what they expect.
- The metric queries must use the deployment label. The shipper already puts
  `deployment_resource_id` and `server_resource_id` on every series, but `DeploymentMetricsService`
  and `HostMetricCharts` select on the server alone. The host charts become per instance.
- `DeploymentResponse.server` becomes a list of instances with the role, the index and the server.
  The generated client and the deploy wizard follow. The wizard asks for a server type for each
  slot, and not once for the pair.
- Four test files hold the present rule and must change: the service environments repository test,
  the deployment service test, the java spring resource group test and the frontend deploy spec.
- The glossary changes for _service environment_, _deployment_ and _server_, and it gets
  _placement slot_ and _deployment instance_.
- Nothing sends traffic to more than one machine. A tenant domain serves static pages from the
  bucket, and no proxy points at a tenant machine. So uniform replicas of an application have no
  path for their traffic yet. A fan-out by role, such as a database primary and its replica, works
  with what is here. A load balancer is a later record.

## Open questions

- Does a machine of a slot get replaced in the slot, or does the slot get a new machine? The answer
  says whether the slot or the machine owns the wireguard identity in the end.
- Is the index dense and stable? A scale-down from three to two must not give new numbers to the
  machines that stay.
- Does a database fan-out mean managed streaming replication in the role, or independent instances?
  The role is not part of this record, but the answer says whether a role is a difference the
  provisioner must know.

## Alternatives considered

- **Several active deployments, one for each machine.** This removes
  `idx_deployments_service_environment_active`, and with it the one diff job for one pair. The
  supersede chain, the takeout of a deployment and the undeploy of ADR 0001 all speak of one
  rollout. Several rollouts for one pair make each of them ambiguous.
- **A list of parents in the gate.** `ParentStatusReference` is one reference, and every job of the
  controller uses it. A list changes the framework for one entity that needs it.
- **The instance gated on its deployment instead of its server.** `asStatusParent` accepts only a
  named reference that has a status, and the reference to a deployment is neither. The server gate
  needs no change and says what the machine can do.
- **The run keyed on the deployment, as it is now.** The marker scopes stay correct, because one
  machine holds one instance. But the events of all machines go into one history, and
  `lastRunSuccessful` then answers for the deployment and not for the machine that failed.
- **A `servers` column that names the service.** A machine that holds several services cannot have
  one, and the placement belongs to the pair, which outlives a rollout.
- **A multi-host ansible inventory for one deployment.** One run for several machines gives one
  failure for all of them, and the marker scopes and the callback secrets are per machine anyway.
- **The wireguard key on the server row.** It is unique for each machine, but a replacement machine
  then gets a new identity, and every device that trusts the old one stops connecting.
