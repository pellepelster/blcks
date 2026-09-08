# Multi-node scheduling

A proposal, not a decision. The controller runs as one node today. This document
records what a second node breaks, and what makes more than one node safe. It
comes from the controller review of 2026-09-01, where the lock timeout of
`Constants.defaultLockConfig` is an open bug (see
[Controller findings](controller-review-findings.md)).

## What one node gives the controller today

- **Quartz holds its jobs in memory.** No `spring.quartz.job-store-type` is set,
  so the scheduler is `quartzScheduler_$_NON_CLUSTERED`. Each service builds its
  jobs again at every start with `JobManager.createJobsForExisting`.
- **The start empties three tables.** `JobManager.cleanupEphemeralData` deletes
  all shedlock rows and all quartz jobs. `EntityStatusService
  .cleanupEphemeralData` deletes all status rows.
- **ShedLock is a mutex inside one process.** It keeps the diff job and the
  apply job of one entity apart, because both use the entity id as the lock
  name. The health check uses a name of its own.
- **A recurring trigger has a phase of its own.** Every entity of a type shares
  one interval, so the jobs built in one loop would fire together and stay in
  step. `JobManager.createAndScheduleJob` moves the first fire by an offset in
  `[0, interval * solidblocks.jobs.jitter-factor)`, which
  `SolidblocksJobsConfiguration.jitterMillis` computes from the entity id and
  the job name. The offset is computed, not drawn at random, so an entity keeps
  its place when the jobs are built again. A caller that must not wait for the
  phase uses `JobManager.scheduleOneShot` or
  `JobManager.createAndScheduleJobNow`.
- **The drain of an entity is local.**
  `JobManager.stopAndDeleteAllJobsForEntity` reads
  `Scheduler.currentlyExecutingJobs` and calls `Scheduler.interrupt`. Quartz
  sends neither to another node, in any configuration.

## What a second node breaks

1. **Each node schedules its own copy of every job.** Every node runs
   `createJobsForExisting` at start, and an API request schedules on the node
   that serves it. With two nodes, every entity has two triggers. ShedLock is
   then the only thing that keeps the two runs apart, and "skipped execution
   because it was locked" becomes the usual message.
2. **The start deletes the state of the other nodes.** A node that restarts
   deletes the shedlock rows of the runs that are in flight elsewhere. Two
   applies of one entity can then run together. The status wipe removes what the
   other nodes maintain. Both are safe only while the controller is alone.
3. **The drain of a superseded deployment reports success and does nothing.**
   Node A cannot see or interrupt a run on node B, so
   `stopAndDeleteAllJobsForEntity` returns `true` while node B still reconciles
   the superseded deployment. `DeploymentBusyException` stops protecting the
   handover. No lock timeout repairs this.

## Prerequisites

These three are correct for one node as well. Do them first, in this order.

1. **A job removes itself when its entity is gone.** PR #51 does this. It is
   defensive today, because the start deletes every job. It is necessary as soon
   as the jobs live longer than the process.
2. **Remove the three deletes at start.** ShedLock rows expire without help. The
   quartz jobs become durable. The status rows become state. The rule "the first
   status of an entity writes no activity log entry" in
   `EntityStatusService.updateStatus` exists because the table is emptied, so
   that rule changes with it.
3. **Make the cancel of a run a fact in the database.** `checkInterrupted` gives
   the checkpoints already. Let it also read the state of the entity - deleted,
   or superseded, or a cancel token - and not only the local `@Volatile` flag.
   `stopAndDeleteAllJobsForEntity` then waits for the lock row or a run row, and
   not for a local thread. `DeploymentService.create` answers 409 from the
   database.

## Two ways to go on

### Leader election

One node runs the scheduler. All nodes serve the API. Quartz keeps its jobs in
memory, and the drain of point 3 is correct again, because every run is in one
process.

The API nodes must stop scheduling. Today `DeploymentService.create` and every
`@PostConstruct` schedule into the local store, which on a follower never fires.
The leader therefore makes `createJobsForExisting` periodic: it compares the
entities in the database against the jobs it holds, and adds or removes jobs.
That is the same reconcile pattern the rest of the controller uses. The API
nodes only write rows.

Cost: the first diff of a new deployment waits for one reconcile interval,
instead of starting at once through `scheduleOneShot`. A failover takes the
lifetime of the leader lock.

### Clustered Quartz

Set `spring.quartz.job-store-type=jdbc` and
`org.quartz.jobStore.isClustered=true`. This needs:

- a liquibase changeset for the `QRTZ_*` tables,
- clocks in sync between the nodes, which Quartz requires,
- a misfire instruction on the repeating triggers. This is done:
  `JobManager` builds every repeating schedule with
  `withMisfireHandlingInstructionNextWithRemainingCount`, because the default
  fires every missed run and puts the phased triggers back on one tick.
- `requestRecovery(false)`. Every job is a reconcile loop, and the next tick is
  the recovery.

This shares the load over the nodes. It is more parts than leader election, and
it still needs prerequisite 3, because Quartz does not send an interrupt to
another node.

**Recommendation: leader election.** The work of the controller is reconcile
loops against provider APIs, so it waits for other systems more than it
computes. Availability is the reason for a second node here, not throughput.

## What is already safe for more than one node

- A provisioning run holds no state between runs, and
  `ProviderCredentialsService` resolves its credentials for each run.
- The ansible events endpoint records into the database, and a load balancer can
  send an event to any node.
- `TakeoutJob` claims its work with `takeouts.markRunning`, which is a claim in
  the database and not a local lock.

What needs a lock: `TakeoutService.sweepPeriodically`, because every node sweeps
otherwise, and `CaddyProxyManager.reconcilePeriodically` if the nodes share one
caddy instead of one for each node.

## What the lock timeout becomes

After the prerequisites, `lockAtMostFor` guards only the stale lock of a node
that died. It no longer has to be longer than an apply, because Quartz or the
leader keeps the second run away. A generous value of 30 to 60 minutes is then
correct, and the recovery of a dead node is a separate mechanism.
