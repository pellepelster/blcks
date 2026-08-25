# Log diff results from the diff jobs into the activity log

## Goal

When a diff job finds drift, the entity's activity log shows one entry per changed
resource with the individual changes hanging under it:

```
resource hetznerserver 'tenant1-default-app-x1' has changes
  serverType should be 'cx22' but was 'cx11'
  image changed and requires recreate
resource hetznervolume 'tenant1-default-app-data' is missing
```

Today none of this is recorded: the diff jobs get their diff from
`Provisioner.diff(resourceGroups)`, the one-argument overload that passes
`ActivityLogContext.loggerOnly()`, so every line the provisioner produces reaches
the application log only.

## What already exists

- `BaseResourceGroupDiffJob.entityStatus` (`blcks-controller/.../controller/jobs/BaseResourceGroupDiffJob.kt`)
  already has the diff result in hand and already branches on
  `diffs.entries.flatMap { it.value }.any { it.status != up_to_date }`. Its three
  subclasses - `ServerDiffJob`, `DeploymentDiffJob`, `EnvironmentDiffJob` - inherit
  the behaviour, so there is exactly one change point. (`ServiceDiffJob`,
  `TenantDiffJob` and `DomainDiffJob` are plain `BaseEntityStatusJob`s with no
  resource diff, and are out of scope.)
- `ActivityLogService.scope(entity, message) { … }` writes a parent entry and hands
  back a scope whose `log`/`scope` calls hang under it - the nesting the request asks
  for, arbitrarily deep.
- `ResourceDiff.resource.logText()` (`BaseResource.logText()`) already renders
  `hetznerserver 'tenant1-default-app-x1'` - resource type plus name.
- `ResourceDiffItem.logText()` already renders a change as
  `serverType should be 'cx22' but was 'cx11'` / `image changed and requires recreate`
  / `volumeSize is missing`.
- The frontend (`activity-log-list.ts`) derives depth from `parent` in one pass, so a
  nested entry renders indented with no frontend change.

## The one real design problem: repetition

`JobConfiguration.DEFAULT_DIFF_CHECK_INTERVAL` is **30 seconds**. An entity that has
drift nothing fixes - a server that is `ok`, where `ServerDiffJob.onDiff` deliberately
refuses to apply - would otherwise write the same tree into the activity log twice a
minute, forever.

So the entries must be written on a *transition*, not on every run. The diff job
already reads `entityStatusService.latest(entity)?.status` for exactly this kind of
question. Log only when the status this run reports differs from the one the entity
already carries, i.e. when the entity *enters* the pending status:

- `ok` -> drift found -> status becomes `pending`: logged once.
- still `pending` on the next run 30s later: not logged again.
- apply fixes it -> `ok`; drift returns later -> logged again.

`BaseEntityStatusJob` already calls `onStatusChange(entity, old, new, jobData)` on
exactly that condition, which is the natural hook - but it does not carry the diff, so
the simplest form is to keep the decision inside `entityStatus` where the diff is in
scope (see step 2).

Accepted limitation: while an entity stays `pending`, a *changed* change set is not
re-logged. If that turns out to matter, refine later by remembering a fingerprint of
the rendered lines per entity id (in-memory map on the job manager, or a column) and
logging when the fingerprint differs rather than when the status differs. Not worth
the state on the first pass.

## Steps

### 1. A renderer next to the diff model

In `blcks-api/.../api/diff/ResourceDiff.kt`, beside the existing
`List<ResourceDiff>.logText()`, add a structured rendering both the activity log and
any future consumer can use - a flat list of (line, severity-worthiness, children)
rather than the pre-indented string `logText()` produces:

```kotlin
data class ResourceDiffLog(val line: String, val warning: Boolean, val changes: List<String>)

fun List<ResourceDiff>.activityLogEntries(): List<ResourceDiffLog>
```

Mapping per `ResourceDiffStatus`, with `resource = it.resource.logText()`:

| status           | line                                  | children                                |
| ---------------- | ------------------------------------- | --------------------------------------- |
| `has_changes`    | `resource $resource has changes`      | `changes.filter { it.hasChanges() }.map { it.logText() }` |
| `missing`        | `resource $resource is missing`       | same (usually empty)                    |
| `parent_missing` | `resource $resource is missing`       | none                                    |
| `tainted`        | `resource $resource is tainted`       | none                                    |
| `unknown`        | `could not determine status for resource $resource` (warning) | none    |
| `up_to_date`     | not logged                            | -                                       |
| `duplicate`      | not reachable - `Provisioner.diff` returns `Error` for it | -    |

Note on wording: `logText()` already names the kind (`hetznerserver 'x'`), so
`resource hetznerserver 'x' has changes` says "resource" once as a category word and
the concrete kind once. That matches the request. It differs from the entity-logging
rule in CLAUDE.md ("never prefix the kind"), which is about `Entity.logText()`; if the
prefix reads as redundant, drop the leading `resource ` and the line becomes
`hetznerserver 'x' has changes`, which is what `Provisioner` writes today.

Unit-test this in `blcks-api` against hand-built `ResourceDiff`s - one case per status,
plus one asserting `up_to_date` produces nothing.

### 2. Write the entries from `BaseResourceGroupDiffJob`

In `entityStatus`:

- Take `ActivityLogService` from the application context the way the class already
  takes `ProvisionerFactory` (`applicationContext.getBean(...)`), or promote it to a
  `protected` field on `BaseEntityJob` next to `entityStatusService`. The latter is
  tidier - the apply job will want it next.
- Move the `val currentStatus = entityStatusService.latest(entity)?.status` read out of
  the `if` and above the changes check (it is already read there; the only difference
  is that it now also gates the logging).
- In the has-changes branch, before `afterUnlock { onDiff(...) }`:

```kotlin
if (currentStatus != pendingStatus) {
    diffs.values.flatten().activityLogEntries().forEach { entry ->
        activityLogService.scope(entity, entry.line) { scope ->
            entry.changes.forEach { scope.log(ActivityLogSeverity.info, it) }
        }
    }
}
```

  `scope` is used even for an entry with no children so every resource line is a root
  entry; `ActivityLogService.list` pages over roots, so one diff run yields one root
  per changed resource. If a single collapsible entry per run reads better, wrap the
  whole loop in an outer `activityLogService.scope(entity, "diff found changes")` and
  hang the resource scopes under it - three levels instead of two. Two levels is what
  was asked for; start there.

- Warning-status entries (`unknown`) log with `ActivityLogSeverity.warning`.
- The `Error` branch (`failed to create diff for …`) should also record, as an
  `ActivityLogSeverity.error` entry against the entity, so a diff that cannot even run
  is visible in the log and not just in the container log. Gate it the same way -
  only when the entity is not already in `errorStatus` - or it repeats every 30s too.

### 3. Do not wire the provisioner's `ActivityLogContext` in

Tempting, since `ActivityLogContext` exists, is tested
(`ActivityLogContextTest`), documents exactly this use case ("an explicit flush once
the diff found changes") and is unused in production. It is the wrong fit *for the diff
job*: `Provisioner.diff` writes `creating diff for <resource>` and
`<resource> is up-to-date` as `info` for every resource, so a buffered context would
record the whole sweep, not the changes. Bending it to the requested shape means
rewording the provisioner's lines, which also changes what the apply path logs.

Leave `ActivityLogContext` for `BaseResourceGroupApplyJob`, where progress *should*
stream while it happens - a separate change, worth doing next.

### 4. Tests

- `blcks-api`: unit tests for `activityLogEntries()` per status (step 1).
- `blcks-controller`: a `@BackendServiceTest` alongside `ServerDiffJobTest` -
  `BaseResourceGroupDiffJobTest` next to the existing `BaseResourceGroupApplyJobTest` is
  the closer home, since the behaviour lives on the base class. Assert against
  `activityLogService.logs(adminPermissions(), entity.id)`, the way
  `ActivityLogContextTest` does:
  - a diff finding changes on an entity that is not pending records one root per
    changed resource, with the change lines as its children (`entry.parent shouldBe root.id`);
  - a diff finding changes on an entity that is already pending records nothing;
  - a diff finding no changes records nothing.
- Kotest assertions, backticked test names, no integration tag - the existing diff job
  tests run against the testbed with `@DisableJobs`.

## Files touched

| File | Change |
| ---- | ------ |
| `blcks-api/.../api/diff/ResourceDiff.kt` | add `ResourceDiffLog` + `List<ResourceDiff>.activityLogEntries()` |
| `blcks-controller/.../controller/jobs/BaseResourceGroupDiffJob.kt` | write the entries, gated on the status transition |
| `blcks-controller/.../controller/jobs/BaseEntityJob.kt` | (optional) expose `activityLogService` as a protected field |
| `blcks-api/src/test/.../ResourceDiffLogTest.kt` | new |
| `blcks-controller/src/test/.../jobs/BaseResourceGroupDiffJobTest.kt` | new |

No database change (`ACTIVITY_LOG` already carries `parent`/`root`), no API change,
no frontend change.
