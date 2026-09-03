# ADR 0006: A role marker carries the version that wrote it

Status: proposed, 2026-09-03.

## Context

Ansible-playbook has no plan mode. Thus the provisioner cannot ask a machine what a role would
change. It asks the machine what was applied to it last. Every run writes one marker file per
role under `/var/lib/blcks/roles/<scope>/<role name>`. The file holds a fingerprint.
`RoleMarkers.fingerprint` makes that fingerprint from three things:

- the name of the role;
- the vars the role is told, less the vars the role calls volatile;
- the names of the files the role stages, but not their content.

`AnsibleRolesProvisioner.diff` reads the markers back and compares them with the markers the roles
it is about to apply would write. Equal markers are `up_to_date`. Different markers are
`has_changes`. No marker at all is `missing`.

The implementation of the role is in none of the three. The role is a directory in the
`blcks.cloud` collection, and that collection is a resource of the controller: it is on the
classpath, and `BundledAnsibleCollections` unpacks it for each run. A change in that directory is
a change in what the role does, and the fingerprint does not see it:

- a task added to `postgres_standalone/tasks/main.yml`;
- a changed line in `pgbackrest.conf.j2`;
- a new package in `common`;
- a new default in `defaults/main.yml`.

Thus a machine that already carries a matching marker never gets the new role. The diff reports
`up_to_date`, the apply does not run, and the change reaches new machines only. This is silent: no
log line says that a machine is behind, because from the marker's point of view nothing is.

`mise publish:ecr:dev` tags the controller image with the short git revision. Thus there is a
value that names the build, and no code reads it yet.

## Decision

A marker holds the blcks version that wrote it, beside the fingerprint. A marker that a different
version wrote is a change, whatever the fingerprint says.

1. **`blcksVersion()` is one central function.** It gives the version of the running controller,
   as one string, for the whole process. The build puts the value in, and a build that has none -
   a developer's `bootRun` - gets a value that says so. Everything that must name the build calls
   this one function. It lives in `blcks-base`, because `blcks-ansible` and `blcks-controller`
   both need it.

2. **A marker file holds `<fingerprint> <version>`.** `RoleMarkers.of` answers that pair per role,
   the `role_markers` ansible role writes it, and `RoleMarkers.parse` reads it back.

3. **A marker with no version is a marker of an older blcks.** The markers on the machines of a
   running installation hold a bare fingerprint. They read as a version that is not the current
   one, thus the first diff after the upgrade reports `has_changes` for them. No migration writes
   anything to those machines: the apply that follows rewrites the marker in the new shape.

4. **The comparison is equality, not order.** A git revision has no order, so "older" cannot be
   read off two of them. A marker whose version is not `blcksVersion()` is a change. This also
   answers a downgrade, which an ordering would report as up to date and roll nothing out.

5. **`AnsibleRolesProvisioner.markerStatus` compares the pairs.** It compares what it read with
   what `RoleMarkers.of` answers for the roles it would apply, which now carries the version. The
   three outcomes do not change. Nothing else in the provisioner changes: a machine that cannot be
   asked still says nothing either way, and a failed run still has changes.

## Consequences

**Every machine is applied again after every upgrade of the controller.** This is the cost, and it
is the point: a role whose implementation changed reaches the machines that already run it. The
roles are idempotent, so an apply that has nothing to do changes nothing on the machine. It is not
free: it is one apply per deployment, it takes the time an ansible run takes, and it writes an
activity log entry that a reader did not ask for. An installation that upgrades often applies
often.

**The version is too coarse to say which role changed.** It says that the build changed. Every
role of every machine is then applied again, including the roles whose directory nobody touched.

**The refinement this opens the door to is a per-role fingerprint of the role's own files.** The
collection is on the controller's classpath, and the same code that unpacks it can hash the files
under `roles/<role name>/` into the role's fingerprint. That is exact: a changed template applies
that one role, and a build that changed nothing applies nothing. It also needs no discipline of
anyone - unlike a version number in the role, which a change can forget to raise, and a forgotten
raise is the fault this record is about. `blcksVersion()` is the step that makes the marker carry
a version at all; the per-role hash is what makes it precise, and it is not decided here.

## What has to be built

- `blcksVersion()` in `blcks-base`, and the build that puts the value in.
- `RoleMarkers`: the version in `of`, `parse` and the marker format. `readCommand` already reads
  the whole file, so it does not change.
- `role_markers`: writes the pair.
- `AnsibleRolesProvisioner.markerStatus`: compares the pair.
- Tests: a marker of another version has changes; a marker of this version and an equal
  fingerprint is up to date; a bare fingerprint - what an older blcks wrote - has changes.
