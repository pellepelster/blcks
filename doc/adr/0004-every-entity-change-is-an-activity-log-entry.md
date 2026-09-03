# ADR 0004: Every entity change makes an activity log entry

Status: accepted, 2026-09-03.

## Context

The activity log is the record that a tenant reads. It answers one question: what happened to my
resources, and who made it happen. `ActivityLogService` writes the entries,
`ActivityLogsRepository` keeps them, and the console shows them for one entity and for its
children.

The log is not complete. Some services write an entry when they change an entity, and other
services do not. A tenant who deletes a service sees no line for the delete. A tenant who uploads
an artifact sees no line for the upload. The entries that do exist are also not consistent: some
give the entity and the reason, and some give only the entity.

Three properties of the code make the gaps easy to create.

The entry is written by the caller, not by the repository. `ActivityLogsRepository.log` is a
different call from `ServicesRepository.create`, so a new mutation compiles and runs with no entry.
Nothing fails when the entry is missing.

`Entity.expand()` accepts only the entities that have a column in the `activity_log` table, or that
belong to one. It throws `IllegalArgumentException` for a provider, a server type, a user, a
service/environment pair and a placement slot. So a mutation of these entities cannot write an
entry at all, and an added call would fail at run time.

The severity and the words of the message are the choice of each call site. `ActivityLogSeverity`
has `info`, `warning` and `error`, but no rule says which change gets which one.

The application log is not a replacement. It holds lines that only an operator reads, it is not
filtered by tenant permissions, and it must not hold PII.

## Decision

Every change of a persisted entity in the controller makes one activity log entry that a tenant can
read.

1. **Scope.** The rule applies to the creation, the update and the deletion of an entity that a
   tenant owns or that a tenant sees: tenant, resource group, environment, user, service, service
   configuration, deployment, server, domain, domain assignment, artifact, takeout, connect device
   and secret. It applies to a change that an operator makes for a tenant in the same way as to a
   change that the tenant makes.

   The rule does not apply to a change that only records an observation of a thing that blcks does
   not control. The health status, the metrics, the ansible events and the timestamp of the last
   run are observations. `EntityStatusService` and `EntityHealthService` write an entry when the
   status changes, and that stays the behavior for observations.

   The rule does not apply to a shared entity that no tenant sees, which is the provider and the
   server type. These are changed by an operator only, and their entries have no reader. Do not add
   them to `expand()`.

2. **The service writes the entry.** The entry is written in the service that owns the entity, in
   the same transaction as the change, and after the change is known to have happened. A service
   that writes no entry for a mutation is incomplete.

   Two services cannot write their own entries, and both write them one step out. `UserService`
   cannot, because `ActivityLogService` reads the acting user through it and a user service that
   writes entries makes a cycle the container cannot build; `TenantProvisioner` writes that entry,
   and it is the only place that makes a user row. `ArtifactService` cannot, because it is in
   `blcks-core`, which does not see `ActivityLogService`; `ArtifactsController` writes those
   entries, and it is the only place that stores or removes an artifact.

   Where a service cannot write its own entry, write it in the only component that makes the
   change, and give the reason in a comment there. Add an exception only for a reason of this
   kind - a cycle or a module boundary - and never because a call site is more convenient.

3. **The message says what happened, in the words the tenant reads.** Name the entity, then the
   change as a verb in the past: `created`, `updated`, `deleted`, `removed`, `requested`,
   `expired`, `rotated`. Give the fact that makes the line useful, for example the service type,
   the configuration version or the environment. Do not write an identifier that a person cannot
   use, and do not write PII.

   The line is a sentence and not a template. `logText()` is the short form of an entity, and it
   is used where it reads as part of the sentence; where it does not, write the entity out. A
   `logText()` inside another one never reads well, so do not nest them.

   The reader is the tenant, so where the tenant-facing word differs from the word of the model,
   the line uses the tenant-facing one: an activity log entry says **account** where the model
   says **tenant** (see doc/GLOSSARY.md). This applies to the activity log alone. The application
   log, the API and the code keep the words of the glossary.

4. **The severity says how the change is to be read.** A change that succeeded is `info`. A change
   that starts a loss of data or of availability is `warning`, for example an undeploy request or a
   deletion. A change that failed is `error`.

5. **An operation of more than one step is one tree.** Use `ActivityLogService.scope` for an
   operation that makes more than one entry, so the steps hang under the operation. A step that a
   different component finds is given back as an `ActivityLogMessage`, and the component that holds
   the scope writes it. `ServiceManager.afterUpdate` is the pattern.

6. **An entity that has no scope of its own is logged against its nearest parent.** An artifact and
   a takeout are filed under their service. A connect device is filed under its tenant. Add the
   branch to `Entity.expand()` when a new entity needs one, and give the reason in a comment.

7. **A deletion is logged before the rows go.** The entry of a soft delete stays, because the rows
   above it stay. A hard delete removes the entries with the rows, so the entry is for the tenant
   who is still there: the wipe of a tenant is recorded in the application log, not in the activity
   log of the tenant that it removes.

## Consequences

A tenant sees each change of each resource, and the console shows a complete history for an entity.

Each new mutation has one more thing to do. A new service method that changes an entity must write
an entry, and a review must find a method that does not.

`Entity.expand()` grows a branch for each entity that becomes visible to a tenant. The `else` branch
keeps throwing, so an entity that has no branch fails loudly instead of writing an entry that no
reader can find.

The volume of the activity log becomes larger. The table has the tenant, the resource group, the
environment, the service, the deployment, the server and the domain as columns, so the reads stay
filtered; the retention of the table is a separate question that this record does not answer.
