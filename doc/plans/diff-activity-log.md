# Write the results of a diff job to the activity log

## Status

The steps in this plan are complete. The section [Changes to the plan](#changes-to-the-plan)
gives the three differences between this plan and the code.

## Goal

A diff job finds the differences between an entity and its resources at the provider. When the
job finds a difference, the activity log of the entity must show one entry for each resource
that has a difference. The changes of that resource must show below its entry.

This is an example:

```
resource hetznerserver 'tenant1-default-app-x1' has changes
  serverType should be 'cx22' but was 'cx11'
  image changed and requires recreate
resource hetznervolume 'tenant1-default-app-data' is missing
```

The activity log did not have these entries before. The diff jobs get their diff from
`Provisioner.diff(resourceGroups)`. This function has one parameter. It sends
`ActivityLogContext.loggerOnly()` to the provisioner. Thus the provisioner writes its lines to
the application log only.

## Available components

- `BaseResourceGroupDiffJob.entityStatus` has the diff. The function is in the file
  `blcks-controller/.../controller/jobs/BaseResourceGroupDiffJob.kt`. It already examines the
  diff with `diffs.entries.flatMap { it.value }.any { it.status != up_to_date }`.
- Three jobs get their behavior from this class: `ServerDiffJob`, `DeploymentDiffJob` and
  `EnvironmentDiffJob`. Thus you make the change in one location only.
- `ServiceDiffJob`, `TenantDiffJob` and `DomainDiffJob` are different. They are
  `BaseEntityStatusJob` subclasses and do not diff resources. They are not part of this plan.
- `ActivityLogService.scope(entity, message) { … }` writes an entry and gives a scope. Entries
  that you write with that scope show below the entry. The depth is not limited.
- `ResourceDiff.resource.logText()` gives the type and the name of a resource. An example is
  `hetznerserver 'tenant1-default-app-x1'`.
- `ResourceDiffItem.logText()` gives one change. Examples are
  `serverType should be 'cx22' but was 'cx11'` and `image changed and requires recreate`.
- The frontend calculates the depth of an entry from its parent. The file is
  `activity-log-list.ts`. Thus the frontend shows a nested entry correctly, and you do not
  change the frontend.

## Problem: too many entries

`JobConfiguration.DEFAULT_DIFF_CHECK_INTERVAL` is 30 seconds. Some entities keep a difference
that no job corrects. An example is a server with the status `ok`, because `ServerDiffJob.onDiff`
does not apply a server with that status. For such an entity, the job would write the same
entries two times each minute, and it would not stop.

Thus the job must write the entries only when the status of the entity changes. The job already
reads `entityStatusService.latest(entity)?.status`. Write the entries only when the status that
this run reports is different from the status that the entity has. This is the same as: write
the entries only when the entity goes to the pending status.

- The status is `ok`, and the job finds a difference. The status becomes `pending`, and the job
  writes the entries one time.
- The next run is 30 seconds later. The status is `pending` already, and the job writes no
  entries.
- An apply job corrects the difference, and the status becomes `ok`. If the difference occurs
  again, the job writes the entries again.

`BaseEntityStatusJob` calls `onStatusChange(entity, old, new, jobData)` in this condition. But
that function does not receive the diff. Thus keep the decision in `entityStatus`, where the
diff is available. Refer to step 2.

This limitation is permitted: if the changes are different while the entity stays in the pending
status, the job does not write the new changes. If this limitation causes a problem, make a
fingerprint of the entries for each entity id. Then write the entries when the fingerprint
changes. Keep the fingerprint in memory or in a column. Do not do this in the first version.

## Steps

### 1. Add a function that makes the entries

Add the function to `blcks-api/.../api/diff/ResourceDiff.kt`, adjacent to
`List<ResourceDiff>.logText()`. The new function gives a list of entries. Each entry has a line,
a flag for a warning, and its changes. The function `logText()` is different: it gives one
string with indents.

```kotlin
data class ResourceDiffLog(val line: String, val warning: Boolean, val changes: List<String>)

fun List<ResourceDiff>.activityLogEntries(): List<ResourceDiffLog>
```

The variable `resource` is `it.resource.logText()`. Make an entry for each status as follows:

| status           | line                                  | changes                                 |
| ---------------- | ------------------------------------- | --------------------------------------- |
| `has_changes`    | `resource $resource has changes`      | `changes.filter { it.hasChanges() }.map { it.logText() }` |
| `missing`        | `resource $resource is missing`       | the same as `has_changes`               |
| `parent_missing` | `resource $resource is missing`       | none                                    |
| `tainted`        | `resource $resource is tainted`       | none                                    |
| `unknown`        | `could not determine status for resource $resource`, as a warning | none |
| `up_to_date`     | no entry                              | -                                       |
| `duplicate`      | `Provisioner.diff` gives an `Error` before this | -                             |

A note about the words in the line: `logText()` gives the type of the resource, for example
`hetznerserver 'x'`. Thus the line `resource hetznerserver 'x' has changes` gives the word
`resource` one time as a category, and the type one time. This agrees with the request. It does
not agree with the rule for entities in CLAUDE.md, which is about `Entity.logText()`. If the
word `resource` is not necessary, remove it. Then the line is `hetznerserver 'x' has changes`,
which is the line that `Provisioner` writes.

Write unit tests for this function in `blcks-api`. Make a `ResourceDiff` for each status. Add a
test that shows that `up_to_date` gives no entry.

### 2. Write the entries from `BaseResourceGroupDiffJob`

Make these changes in `entityStatus`:

- Get `ActivityLogService` from the application context. The class gets `ProvisionerFactory` in
  the same manner, with `applicationContext.getBean(...)`. As an alternative, add a `protected`
  field to `BaseEntityJob`, adjacent to `entityStatusService`. The alternative is better,
  because the apply job also needs the service.
- Move the line `val currentStatus = entityStatusService.latest(entity)?.status`. Put it before
  the examination of the diff. The job reads the status already. Now the status also controls
  the entries.
- Write the entries in the branch for a diff with differences. Write them before
  `afterUnlock { onDiff(...) }`:

```kotlin
if (currentStatus != pendingStatus) {
    diffs.values.flatten().activityLogEntries().forEach { entry ->
        activityLogService.scope(entity, entry.line) { scope ->
            entry.changes.forEach { scope.log(ActivityLogSeverity.info, it) }
        }
    }
}
```

Use `scope` also for an entry that has no changes. Then each resource has an entry at the top
level. `ActivityLogService.list` shows the entries of the top level in pages. Thus one run of the
job gives one top-level entry for each resource that has a difference. As an alternative, put all
the entries below one entry with the text `diff found changes`. That alternative has three
levels. Two levels are sufficient for the request. Use two levels.

- Write an entry with the severity `warning` for the status `unknown`.
- Write an entry with the severity `error` when the diff does not operate. The message
  `failed to create diff for …` shows this condition. Then the operator sees the failure in the
  activity log and not in the container log only. Use the same control as above: write the entry
  only when the entity does not have the error status. If you do not, the job writes the entry
  each 30 seconds.

### 3. Do not use `ActivityLogContext` for the diff job

`ActivityLogContext` is available, and `ActivityLogContextTest` tests it. Its documentation
gives this use ("an explicit flush once the diff found changes"), and no production code uses it.
But it is not correct for the diff job. `Provisioner.diff` writes `creating diff for <resource>`
and `<resource> is up-to-date` with the severity `info` for each resource. Thus a context with a
buffer would write all these lines and not the differences only. To get the necessary lines, you
must change the lines of the provisioner. That change also changes the lines of the apply
operation.

Keep `ActivityLogContext` for `BaseResourceGroupApplyJob`. That job must show its progress while
it operates. Make that change subsequently, and not as part of this plan.

### 4. Write the tests

- In `blcks-api`, write the unit tests for `activityLogEntries()`. Refer to step 1.
- In `blcks-controller`, write a test with `@BackendServiceTest`. Put the test adjacent to
  `BaseResourceGroupApplyJobTest`, and give it the name `BaseResourceGroupDiffJobTest`. The
  behavior is in the base class, thus this location is correct.
- Read the entries with `activityLogService.logs(adminPermissions(), entity.id)`.
  `ActivityLogContextTest` shows this procedure. Write these tests:
  - The job finds differences, and the entity is not pending. The job writes one top-level entry
    for each resource that has a difference. The changes show below that entry
    (`entry.parent shouldBe root.id`).
  - The job finds differences, and the entity is pending already. The job writes no entries.
  - The job finds no differences. The job writes no entries.
- Use Kotest assertions and test names in backticks. Do not use the tag `integration`. The
  related diff job tests use the testbed with `@DisableJobs`.

## Files

| File | Change |
| ---- | ------ |
| `blcks-api/.../api/diff/ResourceDiff.kt` | add `ResourceDiffLog` and `List<ResourceDiff>.activityLogEntries()` |
| `blcks-controller/.../controller/jobs/BaseResourceGroupDiffJob.kt` | write the entries, controlled by the change of the status |
| `blcks-controller/.../controller/jobs/BaseEntityJob.kt` | optional: add `activityLogService` as a protected field |
| `blcks-api/src/test/.../ResourceDiffLogTest.kt` | new file |
| `blcks-controller/src/test/.../jobs/BaseResourceGroupDiffJobTest.kt` | new file |

The database does not change, because `ACTIVITY_LOG` has the columns `parent` and `root`. The
API does not change. The frontend does not change.

## Changes to the plan

The code is different from this plan in three items:

1. The code uses `activityLogService.log(...)` and the id of the parent entry. It does not use
   `scope`. The value of `scope` is its control of an exception in a block, and the code has the
   changes already. Also, `scope` writes the top-level entry with the severity `info` only. Thus
   `scope` would remove the severity `warning` from the status `unknown`.
2. The code writes an entry for the status `duplicate` with the severity `warning`. It uses the
   message from the provisioner. This plan says that the status does not occur, which is correct
   now. But an entry is better than no entry, if the behavior of the provisioner changes.
3. The code also writes an entry when `createResourceGroup` gives `null`. The reason is the
   same: the diff does not operate.
