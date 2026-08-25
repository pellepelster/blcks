# Architecture

## Storage layout

Every byte a blcks-managed machine keeps on disk lives at a path this layout
derives. A path is never assembled at the call site, and never built from
anything a human can change.

### Storage types

A machine has at most two storage types, and the type is the first thing a path
says:

- **`local`** - storage attached to the machine itself. It lives and dies with
  the machine.
- **`volume`** - storage attached over the network. It survives the machine and
  can be moved to its replacement.

Each type is mounted at `/storage/<type>`, so `/storage/local` and
`/storage/volume`. A machine that has only one of them has only that mount
point. Nothing is stored at `/storage` itself.

### The two roots below a mount point

```
/storage/<type>/data      live data - what a service reads and writes while it runs
/storage/<type>/backup    backup repositories - what a restore reads
```

They never overlap. A tool that restores reads below `backup` and writes below
`data`; a tool that backs up reads below `data` and writes below `backup`.
Neither can be pointed at the other's tree by getting one path segment wrong,
because they do not share a parent below the mount point.

A repository is a backup, whatever entity it belongs to: pgBackRest, restic and
the volume snapshot all live below `backup`, never below `data`. The two roots
carry the same structure underneath, so a repository's path is its data's path
with the root swapped - which is exactly what a restore has to get right.

### Data that belongs to no tenant

Data owned by the platform itself is filed by what wrote it:

```
/storage/<type>/data/<data type>
```

for example, on the controller:

```
/storage/volume/data/caddy          the ingress caddy's certificates, config and logs
/storage/volume/data/postgresql     the controller's own database
```

### Data that belongs to a tenant

Tenant data starts at the tenant and descends through whatever else owns it. Each
owning entity contributes two segments - the plural of its kind, then its
**resource id**:

```
/storage/<type>/data/tenants/<tenant resource id>
/storage/<type>/data/tenants/<tenant resource id>/services/<service resource id>
/storage/<type>/data/tenants/<tenant resource id>/environments/<environment resource id>/services/<service resource id>
```

Entities nest outermost first, so an environment precedes the service inside it.

The kind segment is always plural - `tenants`, `services`, `environments`,
`deployments`, `servers` - so a directory holding many of one kind reads as what
it is, and a new kind needs no decision about how to spell it.

Which entities appear is decided by the context the data comes from, not by
preference:

- **On a machine**, data always belongs to a *deployment*, and a deployment names
  both an environment and a service. Both appear:
  `/storage/<type>/data/tenants/<t>/environments/<e>/services/<s>/<data type>`.
- **In the controller's blob store**, a service's own files - its artifacts, the
  content it serves - belong to the service across every deployment of it. There
  is no deployment to take an environment from, and none appears:
  `/storage/<type>/data/tenants/<t>/services/<s>/<data type>`.
- Data owned by a tenant and nothing smaller stops at the tenant directory.

A service is not itself scoped to an environment - it is owned by a resource
group under a tenant, and an environment reaches it only through a deployment. So
the environment segment comes from the deployment that put the data on the
machine, never from the service.

An entity's resource id is its **own**, never a composite built from its parents.
`environmentResourceId` renders `<tenant>-<environment>` for the provider account
an environment is keyed by; a path segment uses the bare id, because the tenant
is already a segment and repeating it would let two spellings of one path exist.

This is exactly what `BlobPath` renders - tenant, then a `<kind>/<resource id>`
pair per owning entity, then the segments below. The layout on a machine and the
layout in the blob store are one layout, and there is nothing to keep in sync
between them.

### The last segment is always the data type

Whatever the context, the directory that finally holds bytes is named after the
kind of data in it, and nothing else is written beside it:

```
/storage/local/data/tenants/<t>/environments/<e>/services/<s>/postgresql
/storage/local/backup/tenants/<t>/environments/<e>/services/<s>/pgbackrest
```

A subsystem owns its data type directory exclusively. Two subsystems of one
service never share a directory, so neither can write over the other's files
whatever it names them.

### Why data cannot be overwritten by accident

The layout is the guard, not the code that uses it. Each rule below removes one
way two different things can end up at one path:

- **Every segment is a resource id, never a name.** A resource id is unique on
  its own and means nothing outside the system. A name is unique only inside its
  parent, is chosen by a human, and a new entity can take the name a deleted one
  had - which would put it straight on top of the old entity's bytes.
- **A path is complete or it is not used.** Tenant, environment, service and
  data type all appear. No prefix of a data directory is itself a data
  directory, so an entity's directory is never the place another entity's bytes
  go.
- **Every path is derived in one place** - `ModelConstants` on the controller,
  and the role variable it is passed in on the machine. A path half-built in one
  place and finished in another drifts, and the drifted one points at somebody
  else's data.
- **Nothing writes to `/storage/<type>` unless the intended filesystem is
  mounted there.** A volume that failed to mount must fail the run, never fill
  the machine's local disk with data that then shadows the volume on the next
  boot.
- **A filesystem is created only on a device that has none**, and a data
  directory is only ever created, never replaced. Provisioning adds and updates;
  it does not remove. Deleting tenant data is an explicit operation of its own.
- **An initialisation that would write into a non-empty data directory fails.**
  A database initialises into an empty directory or not at all.

### Where a path comes from

The controller derives every tenant path in `ModelConstants` from typed entity
ids, and hands the finished absolute path to the ansible role as a variable. A
role never assembles a tenant path from parts, and never learns a tenant,
environment or service id it would have to join up itself. `BinaryStorage`
addresses stored files by `BlobPath` for the same reason: tenant separation is
part of the type, so an address derived from the owning entities cannot drift
from where the bytes are.
